package com.zhanshuihua.meeting.ai.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhanshuihua.meeting.ai.asr.TranscribeService;
import com.zhanshuihua.meeting.ai.dto.BatchSourceFile;
import com.zhanshuihua.meeting.ai.dto.ChunkGap;
import com.zhanshuihua.meeting.ai.entity.AiBatchItem;
import com.zhanshuihua.meeting.ai.entity.AiTask;
import com.zhanshuihua.meeting.ai.mapper.AiBatchItemMapper;
import com.zhanshuihua.meeting.ai.mapper.AiTaskMapper;
import com.zhanshuihua.meeting.ai.pipeline.AiMinutesJson;
import com.zhanshuihua.meeting.ai.pipeline.FileExtract;
import com.zhanshuihua.meeting.ai.pipeline.MeetingTypeDetector;
import com.zhanshuihua.meeting.ai.pipeline.MinutesPipeline;
import com.zhanshuihua.meeting.ai.pipeline.MinutesReviewer;
import com.zhanshuihua.meeting.ai.pipeline.NormalizedMinutes;
import com.zhanshuihua.meeting.ai.pipeline.TranscriptCorrector;
import com.zhanshuihua.meeting.ai.pipeline.UserRef;
import com.zhanshuihua.meeting.common.BizException;
import com.zhanshuihua.meeting.file.entity.MeetingFile;
import com.zhanshuihua.meeting.file.mapper.MeetingFileMapper;
import com.zhanshuihua.meeting.file.service.FileContentReader;
import com.zhanshuihua.meeting.meeting.entity.Meeting;
import com.zhanshuihua.meeting.meeting.service.MeetingService;
import com.zhanshuihua.meeting.minutes.service.MinutesService;
import com.zhanshuihua.meeting.org.entity.SysUser;
import com.zhanshuihua.meeting.org.mapper.SysUserMapper;
import com.zhanshuihua.meeting.todo.service.TodoService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 异步执行器：状态机每一步都落库，前端轮询 ai_task 就能看到进度。
 * 单文件：转写/读取 -> 切块 -> 抽取 -> 归并 -> 归一化。
 * 批量：逐文件执行上述流程 -> 跨文件归并 -> 一份统一纪要草稿。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiTaskRunner {

    private final AiTaskMapper taskMapper;
    private final AiBatchItemMapper batchItemMapper;
    private final MeetingService meetingService;
    private final MinutesService minutesService;
    private final TodoService todoService;
    private final TranscribeService transcribeService;
    private final MinutesPipeline pipeline;
    private final MinutesReviewer reviewer;
    private final MeetingTypeDetector typeDetector;
    private final TranscriptCorrector corrector;
    private final AiTraceService traceService;
    private final SysUserMapper userMapper;
    private final MeetingFileMapper fileMapper;
    private final FileContentReader contentReader;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ConcurrentHashMap<String, Thread> runningThreads = new ConcurrentHashMap<>();
    private final Set<String> cancelledTaskNos = ConcurrentHashMap.newKeySet();

    public void cancel(String taskNo) {
        if (!StringUtils.hasText(taskNo)) {
            return;
        }
        cancelledTaskNos.add(taskNo);
        Thread worker = runningThreads.get(taskNo);
        if (worker != null) {
            worker.interrupt();
        }
    }

    public boolean isCancelled(String taskNo) {
        return StringUtils.hasText(taskNo) && cancelledTaskNos.contains(taskNo);
    }

    @Async("aiExecutor")
    public void run(Long taskId) {
        AiTask task = taskMapper.selectById(taskId);
        if (task == null) {
            return;
        }
        long start = System.currentTimeMillis();
        cancelledTaskNos.remove(task.getTaskNo());
        runningThreads.put(task.getTaskNo(), Thread.currentThread());
        task.setStartedAt(LocalDateTime.now());
        task.setStatus("QUEUED");
        task.setStage("QUEUED");
        taskMapper.updateById(task);
        try {
            if (isBatch(task)) {
                runBatch(task, start);
            } else {
                runSingle(task, start);
            }
        } catch (Exception e) {
            if (isCancelled(task.getTaskNo()) || Thread.currentThread().isInterrupted()) {
                log.info("AI 任务已手动终止 taskNo={}", task.getTaskNo());
            } else {
                log.error("AI 任务失败 taskNo={}", task.getTaskNo(), e);
                failTask(task, e, start);
            }
        } finally {
            runningThreads.remove(task.getTaskNo());
            cancelledTaskNos.remove(task.getTaskNo());
            Thread.interrupted();
        }
    }

    /* ================= 单文件 ================= */

    private void runSingle(AiTask task, long start) {
        MeetingFile file = findFileByTaskNo(task.getTaskNo());
        boolean explicitFile = (file != null);

        // ① 转写 / 读取文字稿（阶段 1：0% ~ 45%）
        step(task, "TRANSCRIBING", "TRANSCRIBE", 8);
        updateFileStatusByTaskNo(task.getTaskNo(), "TRANSCRIBING", null);
        Meeting meeting = meetingService.getMeeting(task.getBizId());
        List<UserRef> whitelist = buildWhitelist(meeting);
        List<String> names = whitelist.stream().map(UserRef::name).distinct().toList();
        // 会议级“整理纪要”入口不会把 taskNo 写回文件；按 audio_path 找回源文件，
        // 否则 ASR 分句只存在内存里，文件预览永远拿不到 segments。
        if (!explicitFile) {
            file = findByMeetingAudio(meeting);
            if (file != null) {
                file.setTaskNo(task.getTaskNo());
                file.setParseStatus("TRANSCRIBING");
                fileMapper.updateById(file);
            }
        }
        String transcript;
        String segmentsJson = null;
        String asrModel = null;
        long asrCostMs = 0L;
        if (explicitFile) {
            if ("TEXT".equals(file.getCategory())) {
                transcript = StringUtils.hasText(file.getContent())
                        ? file.getContent() : contentReader.readText(file);
                if (!StringUtils.hasText(transcript)) {
                    throw new BizException("文字稿内容为空");
                }
                traceService.artifact(task.getId(), "TRANSCRIBE_RAW", transcript);
                transcript = corrector.correct(transcript);
                traceService.artifact(task.getId(), "TRANSCRIBE", transcript);
                saveFileContent(file, transcript, "MANUAL", null, null);
                meetingService.replaceTranscript(meeting.getId(), transcript, "MANUAL", null);
            } else {
                if (StringUtils.hasText(file.getContent())) {
                    transcript = file.getContent();
                    segmentsJson = file.getTranscriptSegments();
                    asrModel = file.getAsrModel();
                } else {
                    long asrStart = System.currentTimeMillis();
                    com.zhanshuihua.meeting.ai.asr.TranscribeResult tr =
                            transcribeService.transcribeDetail(file.getFilePath(), names);
                    transcript = tr.text();
                    segmentsJson = tr.segmentsJson();
                    asrModel = tr.asrModel();
                    asrCostMs = System.currentTimeMillis() - asrStart;
                }
                traceService.artifact(task.getId(), "TRANSCRIBE_RAW", transcript);
                transcript = corrector.correct(transcript);
                segmentsJson = correctSegments(segmentsJson);
                traceService.artifact(task.getId(), "TRANSCRIBE", transcript);
                saveFileContent(file, transcript, "ASR", segmentsJson, asrModel);
                meetingService.replaceTranscript(meeting.getId(), transcript, "ASR", asrModel);
            }
        } else {
            boolean existing = StringUtils.hasText(meeting.getTranscript());
            if (existing) {
                transcript = meeting.getTranscript();
                segmentsJson = file == null ? null : file.getTranscriptSegments();
                asrModel = StringUtils.hasText(meeting.getTranscriptModel())
                        ? meeting.getTranscriptModel()
                        : (file == null ? null : file.getAsrModel());
            } else {
                if (!StringUtils.hasText(meeting.getAudioPath())) {
                    throw new BizException("该会议既没有录音也没有文字稿");
                }
                long asrStart = System.currentTimeMillis();
                com.zhanshuihua.meeting.ai.asr.TranscribeResult tr =
                        transcribeService.transcribeDetail(meeting.getAudioPath(), names);
                transcript = tr.text();
                segmentsJson = tr.segmentsJson();
                asrModel = tr.asrModel();
                asrCostMs = System.currentTimeMillis() - asrStart;
            }
            traceService.artifact(task.getId(), "TRANSCRIBE_RAW", transcript);
            transcript = corrector.correct(transcript);
            segmentsJson = correctSegments(segmentsJson);
            traceService.artifact(task.getId(), "TRANSCRIBE", transcript);
            if (!existing) {
                meetingService.applyTranscript(meeting.getId(), transcript, "ASR", asrModel);
                if (file != null) {
                    saveFileContent(file, transcript, "ASR", segmentsJson, asrModel);
                }
            }
        }
        task.setAsrCostMs(asrCostMs);
        if (StringUtils.hasText(asrModel)) {
            task.setAsrModel(truncateAsrModel(asrModel));
        }
        step(task, "TRANSCRIBING", "TRANSCRIBE", 45);

        // 阶段 2：转待办与纪要整理（45% ~ 100%）
        long llmStart = System.currentTimeMillis();

        // ①-2 证据门控：规则先判，模型只能确认或降级；改的是内存里的 Meeting，不落库
        MeetingTypeDetector.Detection detection =
                typeDetector.detect(meeting.getTemplateType(), meeting.getTitle(), transcript);
        if (!detection.finalType().equals(meeting.getTemplateType())) {
            log.info("会议类型门控 taskNo={} {} -> {}：{}",
                    task.getTaskNo(), detection.chosenType(), detection.finalType(), detection.reason());
            meeting.setTemplateType(detection.finalType());
        }
        traceService.artifact(task.getId(), "TYPE_GATE", detection);

        // ② 切块
        step(task, "SEGMENTING", "SEGMENT", 50);
        List<String> chunks = pipeline.segment(transcript);
        if (chunks.isEmpty()) {
            throw new BizException("转写文本为空，无法抽取");
        }
        traceService.artifact(task.getId(), "SEGMENT", Map.of("count", chunks.size(), "chunks", chunks));

        log.info("任务 {} 转写 {} 字，切成 {} 块，白名单 {}", task.getTaskNo(), transcript.length(),
                chunks.size(), names);

        // ③ 逐块抽取：单块失败记缺口继续，全部失败才让任务失败
        step(task, "EXTRACTING", "EXTRACT", 52);
        updateFileStatusByTaskNo(task.getTaskNo(), "EXTRACTING", null);
        List<AiMinutesJson> parts = new ArrayList<>();
        List<ChunkGap> gaps = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            try {
                parts.add(pipeline.extract(task.getId(), meeting, chunks.get(i), i + 1, chunks.size(), names));
            } catch (Exception e) {
                gaps.add(new ChunkGap(i + 1, chunks.size(), errorMessage(e)));
                log.warn("分块抽取失败 taskNo={} 第 {}/{} 块：{}",
                        task.getTaskNo(), i + 1, chunks.size(), e.getMessage());
            }
            int progress = 52 + (int) Math.round((i + 1) * 30.0 / chunks.size());
            step(task, "EXTRACTING", "EXTRACT", Math.min(progress, 82));
        }
        if (parts.isEmpty()) {
            throw new BizException("所有分块抽取失败，共 " + chunks.size() + " 块");
        }
        if (!gaps.isEmpty()) {
            traceService.artifact(task.getId(), "CHUNK_GAPS", gaps);
        }

        // ④ 归并（失败自动退化为本地合并）
        step(task, "MERGING", "MERGE", 86);
        AiMinutesJson merged = pipeline.merge(task.getId(), meeting, parts);
        if (file != null) {
            attachSource(merged, file.getOriginalName());
        }

        // ⑤ 归一化：人名对齐 + 日期换算 + 去重 + 置信度
        step(task, "NORMALIZING", "NORMALIZE", 92);
        NormalizedMinutes normalized = pipeline.normalize(merged, meeting, whitelist, transcript);
        normalized.setConflicts(merged.getConflicts());
        traceService.artifact(task.getId(), "NORMALIZE", normalized);

        // ⑥ 质量复核：只标记不阻断；查不到原文依据的待办降置信度并标人工复核
        MinutesReviewer.ReviewResult review = reviewer.review(normalized, transcript, meeting.getTitle());
        traceService.artifact(task.getId(), "REVIEW", review);
        // 复核不调模型，但这次 step() 仍然必要：它刷新 updated_at，避免被 30 分钟超时回收
        step(task, "NORMALIZING", "REVIEW", 96);

        List<BatchSourceFile> sources = file == null ? null : List.of(sourceFile(file, "SUCCESS"));
        Long minutesId = minutesService.saveAiDraft(meeting.getId(), normalized, task.getId(),
                sources, merged.getConflicts(), null, gaps);
        Long creatorId = meeting.getOrganizerId() == null ? 1L : meeting.getOrganizerId();
        int todoCount = todoService.createAiTodos(meeting.getId(), minutesId, normalized.getTodos(), creatorId);
        meetingService.markMinutesPending(meeting.getId());

        traceService.artifact(task.getId(), "RESULT",
                Map.of("minutesId", minutesId, "todoCount", todoCount));

        long llmCostMs = System.currentTimeMillis() - llmStart;
        task.setAsrCostMs(asrCostMs);
        task.setLlmCostMs(llmCostMs);
        task.setStatus("SUCCESS");
        task.setStage("DONE");
        task.setProgress(100);
        task.setErrorMsg(null);
        task.setCostMs(System.currentTimeMillis() - start);
        task.setFinishedAt(LocalDateTime.now());
        task.setCurrentFile(null);
        taskMapper.updateById(task);
        clearCurrentFile(task);
        markFileStatus(task.getTaskNo(), "SUCCESS", null);
        log.info("AI 任务成功 taskNo={} asr={}ms llm={}ms cost={}ms minutes={} todos={}",
                task.getTaskNo(), asrCostMs, llmCostMs, task.getCostMs(), minutesId, todoCount);
    }

    /* ================= 批量 ================= */

    private void runBatch(AiTask task, long start) {
        List<AiBatchItem> items = loadItems(task.getTaskNo());
        if (items.isEmpty()) {
            throw new BizException("批量任务没有文件");
        }
        Meeting meeting = meetingService.getMeeting(task.getBizId());
        List<UserRef> whitelist = buildWhitelist(meeting);
        List<String> names = whitelist.stream().map(UserRef::name).distinct().toList();

        task.setStatus("TRANSCRIBING");
        task.setStage("TRANSCRIBE");
        task.setProgress(5);
        task.setCurrentFile(items.get(0).getFileName());
        taskMapper.updateById(task);

        int total = items.size();
        List<ChunkGap> gaps = new ArrayList<>();
        // [0]=ASR 累计毫秒数, [1]=转待办/纪要整理累计毫秒数
        long[] phaseCosts = new long[]{0L, 0L};
        Set<String> asrModels = new LinkedHashSet<>();
        for (int index = 0; index < total; index++) {
            AiBatchItem item = items.get(index);
            try {
                gaps.addAll(processBatchItem(task, meeting, item, names, index, total, phaseCosts, asrModels));
                task.setBatchSucceeded(safe(task.getBatchSucceeded()) + 1);
            } catch (Exception e) {
                markItemFailed(item, e);
                task.setBatchFailed(safe(task.getBatchFailed()) + 1);
                log.warn("批量任务文件失败 taskNo={} file={}：{}",
                        task.getTaskNo(), item.getFileName(), e.getMessage());
            }
            task.setProgress(Math.min(85, 5 + (int) Math.round((index + 1) * 80.0 / total)));
            task.setCurrentFile(index + 1 < total ? items.get(index + 1).getFileName() : null);
            task.setAsrCostMs(phaseCosts[0]);
            task.setLlmCostMs(phaseCosts[1]);
            taskMapper.updateById(task);
        }

        if (safe(task.getBatchSucceeded()) == 0) {
            throw new BizException("所有文件解析失败，请检查文件后重试");
        }

        long postMergeStart = System.currentTimeMillis();
        task.setStatus("MERGING");
        task.setStage("MERGE");
        task.setProgress(86);
        task.setCurrentFile(null);
        taskMapper.updateById(task);

        List<AiBatchItem> latest = loadItems(task.getTaskNo());
        List<FileExtract> extracts = new ArrayList<>();
        StringBuilder combined = new StringBuilder();
        List<String> fileTexts = new ArrayList<>();
        boolean hasAudioSuccess = false;
        for (AiBatchItem item : latest) {
            if (!"SUCCESS".equals(item.getStatus()) || !StringUtils.hasText(item.getExtractJson())) {
                continue;
            }
            try {
                AiMinutesJson result = objectMapper.readValue(item.getExtractJson(), AiMinutesJson.class);
                extracts.add(new FileExtract(item.getFileId(), item.getFileName(),
                        item.getCategory(), result));
            } catch (Exception e) {
                log.warn("批量文件抽取结果解析失败 file={}：{}", item.getFileName(), e.getMessage());
            }
            MeetingFile file = fileMapper.selectById(item.getFileId());
            if (file != null && StringUtils.hasText(file.getContent())) {
                fileTexts.add(file.getContent());
                if ("AUDIO".equals(item.getCategory())) {
                    hasAudioSuccess = true;
                }
                combined.append("【").append(item.getFileName()).append("】\n")
                        .append(file.getContent()).append("\n\n");
            }
        }
        if (extracts.isEmpty()) {
            throw new BizException("没有可归并的文件结果");
        }
        if (!fileTexts.isEmpty()) {
            String mergedTranscript = fileTexts.size() == 1
                    ? fileTexts.get(0)
                    : combined.toString().trim();
            String mergedAsrModel = hasAudioSuccess ? joinAsrModels(asrModels) : null;
            meetingService.replaceTranscript(
                    meeting.getId(), mergedTranscript, hasAudioSuccess ? "ASR" : "MANUAL", mergedAsrModel);
        }

        AiMinutesJson merged = pipeline.mergeFiles(task.getId(), meeting, extracts);
        task.setStatus("NORMALIZING");
        task.setStage("NORMALIZE");
        task.setProgress(92);
        taskMapper.updateById(task);

        NormalizedMinutes normalized = pipeline.normalize(merged, meeting, whitelist, combined.toString());
        normalized.setConflicts(merged.getConflicts());

        MinutesReviewer.ReviewResult review = reviewer.review(normalized, combined.toString(), meeting.getTitle());
        traceService.artifact(task.getId(), "REVIEW", review);
        task.setProgress(96);
        taskMapper.updateById(task);

        List<BatchSourceFile> sources = latest.stream().map(this::sourceFile).toList();
        Long minutesId = minutesService.saveAiDraft(task.getBizId(), normalized, task.getId(),
                sources, merged.getConflicts(), task.getTaskNo(), gaps);
        Long creatorId = meeting.getOrganizerId() == null ? 1L : meeting.getOrganizerId();
        int todoCount = todoService.createAiTodos(meeting.getId(), minutesId, normalized.getTodos(), creatorId);
        meetingService.markMinutesPending(meeting.getId());

        int succeeded = safe(task.getBatchSucceeded());
        int failed = safe(task.getBatchFailed());
        traceService.artifact(task.getId(), "BATCH_RESULT", Map.of(
                "minutesId", minutesId, "todoCount", todoCount,
                "succeeded", succeeded, "failed", failed));

        phaseCosts[1] += (System.currentTimeMillis() - postMergeStart);
        task.setAsrCostMs(phaseCosts[0]);
        task.setLlmCostMs(phaseCosts[1]);
        if (!asrModels.isEmpty()) {
            task.setAsrModel(joinAsrModels(asrModels));
        }
        task.setStatus(failed > 0 ? "PARTIAL_SUCCESS" : "SUCCESS");
        task.setStage("DONE");
        task.setProgress(100);
        task.setErrorMsg(failed > 0 ? failed + " 个文件解析失败，未纳入本次纪要" : null);
        task.setCostMs(System.currentTimeMillis() - start);
        task.setFinishedAt(LocalDateTime.now());
        task.setCurrentFile(null);
        taskMapper.updateById(task);
        clearCurrentFile(task);
        log.info("批量任务完成 taskNo={} succeeded={} failed={} asr={}ms llm={}ms cost={}ms minutes={}",
                task.getTaskNo(), succeeded, failed, phaseCosts[0], phaseCosts[1], task.getCostMs(), minutesId);
    }

    private List<ChunkGap> processBatchItem(AiTask task, Meeting meeting, AiBatchItem item,
                                  List<String> names, int index, int total, long[] phaseCosts,
                                  Set<String> asrModels) throws Exception {
        int fileStart = 5 + (int) Math.round(index * 80.0 / total);
        int fileEnd = 5 + (int) Math.round((index + 1) * 80.0 / total);
        int mid = fileStart + (int) Math.round((fileEnd - fileStart) * 0.45);

        boolean audio = "AUDIO".equals(item.getCategory());
        item.setStatus(audio ? "TRANSCRIBING" : "EXTRACTING");
        item.setStage(audio ? "TRANSCRIBE" : "READ");
        item.setProgress(5);
        batchItemMapper.updateById(item);
        task.setStatus(audio ? "TRANSCRIBING" : "EXTRACTING");
        task.setStage(audio ? "TRANSCRIBE" : "EXTRACT");
        task.setProgress(Math.min(mid - 1, fileStart + 2));
        task.setCurrentFile(item.getFileName());
        taskMapper.updateById(task);
        updateFileStatus(item.getFileId(), item.getStatus(), null);

        MeetingFile file = fileMapper.selectById(item.getFileId());
        if (file == null) {
            throw new BizException("文件不存在或已被删除");
        }

        String transcript;
        String segmentsJson = null;
        String fileAsrModel = null;
        if (audio) {
            // 已成功转写过的文件直接复用，避免重跑时重复调用 ASR
            if (StringUtils.hasText(file.getContent())) {
                transcript = file.getContent();
                segmentsJson = file.getTranscriptSegments();
                fileAsrModel = file.getAsrModel();
            } else {
                long asrStart = System.currentTimeMillis();
                com.zhanshuihua.meeting.ai.asr.TranscribeResult tr =
                        transcribeService.transcribeDetail(file.getFilePath(), names);
                transcript = tr.text();
                segmentsJson = tr.segmentsJson();
                fileAsrModel = tr.asrModel();
                phaseCosts[0] += (System.currentTimeMillis() - asrStart);
            }
            if (StringUtils.hasText(fileAsrModel)) {
                asrModels.add(fileAsrModel.trim());
            }
        } else {
            transcript = StringUtils.hasText(file.getContent())
                    ? file.getContent() : contentReader.readText(file);
        }
        if (!StringUtils.hasText(transcript)) {
            throw new BizException("文件内容为空");
        }

        String corrected = corrector.correct(transcript);
        saveFileContent(file, corrected, audio ? "ASR" : "MANUAL", correctSegments(segmentsJson), audio ? fileAsrModel : null);
        meetingService.applyTranscript(meeting.getId(), corrected, audio ? "ASR" : "MANUAL", audio ? fileAsrModel : null);

        item.setProgress(45);
        batchItemMapper.updateById(item);
        task.setAsrCostMs(phaseCosts[0]);
        if (!asrModels.isEmpty()) {
            task.setAsrModel(joinAsrModels(asrModels));
        }
        task.setProgress(mid);
        taskMapper.updateById(task);

        long itemLlmStart = System.currentTimeMillis();
        List<String> chunks = pipeline.segment(corrected);
        if (chunks.isEmpty()) {
            throw new BizException("文件文本为空，无法抽取");
        }

        item.setStatus("EXTRACTING");
        item.setStage("EXTRACT");
        batchItemMapper.updateById(item);
        task.setStatus("EXTRACTING");
        task.setStage("EXTRACT");
        int extractStart = Math.min(fileEnd - 2, mid + 3);
        task.setProgress(extractStart);
        taskMapper.updateById(task);

        List<AiMinutesJson> parts = new ArrayList<>();
        List<ChunkGap> gaps = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            try {
                parts.add(pipeline.extract(task.getId(), meeting, chunks.get(i), i + 1, chunks.size(), names));
            } catch (Exception e) {
                gaps.add(new ChunkGap(i + 1, chunks.size(), errorMessage(e)));
                log.warn("批量文件分块抽取失败 taskNo={} file={} 第 {}/{} 块：{}",
                        task.getTaskNo(), item.getFileName(), i + 1, chunks.size(), e.getMessage());
            }
            item.setProgress(45 + (int) Math.round((i + 1) * 45.0 / chunks.size()));
            batchItemMapper.updateById(item);
            // 逐块推进总进度并续期，避免长文件卡在低进度或被超时回收
            int extractEnd = Math.max(extractStart, fileEnd - 2);
            int curProgress = extractStart + (int) Math.round((i + 1) * (double) (extractEnd - extractStart) / chunks.size());
            task.setProgress(Math.min(extractEnd, curProgress));
            taskMapper.updateById(task);
        }

        if (parts.isEmpty()) {
            throw new BizException("文件所有分块抽取失败，共 " + chunks.size() + " 块");
        }

        AiMinutesJson part = pipeline.merge(task.getId(), meeting, parts);
        attachSource(part, item.getFileName());
        item.setExtractJson(objectMapper.writeValueAsString(part));
        item.setStatus("SUCCESS");
        item.setStage("DONE");
        item.setProgress(100);
        item.setErrorMsg(null);
        batchItemMapper.updateById(item);
        updateFileStatus(item.getFileId(), "SUCCESS", null);

        phaseCosts[1] += (System.currentTimeMillis() - itemLlmStart);
        task.setLlmCostMs(phaseCosts[1]);
        task.setProgress(fileEnd);
        taskMapper.updateById(task);

        log.info("批量文件完成 taskNo={} file={} chunks={} gaps={}",
                task.getTaskNo(), item.getFileName(), chunks.size(), gaps.size());
        return gaps;
    }

    private void failTask(AiTask task, Exception e, long start) {
        String msg = errorMessage(e);
        task.setStatus("FAILED");
        task.setErrorMsg(msg.length() > 900 ? msg.substring(0, 900) : msg);
        task.setCostMs(System.currentTimeMillis() - start);
        task.setFinishedAt(LocalDateTime.now());
        task.setCurrentFile(null);
        taskMapper.updateById(task);
        clearCurrentFile(task);

        if (isBatch(task)) {
            for (AiBatchItem item : loadItems(task.getTaskNo())) {
                if (!"SUCCESS".equals(item.getStatus())) {
                    item.setStatus("FAILED");
                    item.setStage("FAILED");
                    item.setErrorMsg(msg.length() > 500 ? msg.substring(0, 500) : msg);
                    batchItemMapper.updateById(item);
                    updateFileStatus(item.getFileId(), "FAILED", item.getErrorMsg());
                }
            }
        } else {
            markFileStatus(task.getTaskNo(), "FAILED", msg.length() > 500 ? msg.substring(0, 500) : msg);
        }
    }

    private void markItemFailed(AiBatchItem item, Exception e) {
        String msg = errorMessage(e);
        item.setStatus("FAILED");
        item.setStage("FAILED");
        item.setErrorMsg(msg.length() > 500 ? msg.substring(0, 500) : msg);
        batchItemMapper.updateById(item);
        updateFileStatus(item.getFileId(), "FAILED", item.getErrorMsg());
    }

    private String errorMessage(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    /* ================= 通用 ================= */

    private boolean isBatch(AiTask task) {
        return task.getBatchTotal() != null && task.getBatchTotal() > 0;
    }

    private int safe(Integer value) {
        return value == null ? 0 : value;
    }

    private List<AiBatchItem> loadItems(String taskNo) {
        return batchItemMapper.selectList(Wrappers.<AiBatchItem>lambdaQuery()
                .eq(AiBatchItem::getBatchTaskNo, taskNo)
                .orderByAsc(AiBatchItem::getId));
    }

    private MeetingFile findFileByTaskNo(String taskNo) {
        if (!StringUtils.hasText(taskNo)) {
            return null;
        }
        return fileMapper.selectOne(Wrappers.<MeetingFile>lambdaQuery()
                .eq(MeetingFile::getTaskNo, taskNo)
                .last("LIMIT 1"));
    }

    /** 会议级 AI 任务的源录音：audio_path 与 meeting_file.file_path 一致。 */
    private MeetingFile findByMeetingAudio(Meeting meeting) {
        if (meeting == null || !StringUtils.hasText(meeting.getAudioPath())) {
            return null;
        }
        return fileMapper.selectOne(Wrappers.<MeetingFile>lambdaQuery()
                .eq(MeetingFile::getMeetingId, meeting.getId())
                .eq(MeetingFile::getFilePath, meeting.getAudioPath())
                .orderByDesc(MeetingFile::getId)
                .last("LIMIT 1"));
    }

    private void saveFileContent(MeetingFile file, String content, String source) {
        saveFileContent(file, content, source, null);
    }

    /** 分句文本也走一次术语纠错，保证预览与正文一致。 */
    private String correctSegments(String segmentsJson) {
        if (!StringUtils.hasText(segmentsJson)) {
            return null;
        }
        try {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> segments = objectMapper.readValue(segmentsJson, List.class);
            for (Map<String, Object> segment : segments) {
                Object text = segment.get("text");
                if (text != null) {
                    segment.put("text", corrector.correct(String.valueOf(text)));
                }
            }
            return objectMapper.writeValueAsString(segments);
        } catch (Exception e) {
            return segmentsJson;
        }
    }

    private void saveFileContent(MeetingFile file, String content, String source, String segmentsJson) {
        saveFileContent(file, content, source, segmentsJson, null);
    }

    private void saveFileContent(MeetingFile file, String content, String source, String segmentsJson, String asrModel) {
        file.setContent(content);
        file.setContentSource(source);
        if (StringUtils.hasText(segmentsJson)) {
            file.setTranscriptSegments(segmentsJson);
        }
        if (StringUtils.hasText(asrModel)) {
            file.setAsrModel(truncateAsrModel(asrModel));
        }
        fileMapper.updateById(file);
    }

    private String joinAsrModels(Set<String> models) {
        if (models == null || models.isEmpty()) {
            return null;
        }
        return truncateAsrModel(String.join(" / ", models));
    }

    private String truncateAsrModel(String model) {
        if (!StringUtils.hasText(model)) {
            return null;
        }
        String trimmed = model.trim();
        return trimmed.length() <= 120 ? trimmed : trimmed.substring(0, 117) + "...";
    }

    private void updateFileStatus(Long fileId, String status, String errorMsg) {
        if (fileId == null) {
            return;
        }
        var update = Wrappers.<MeetingFile>lambdaUpdate()
                .eq(MeetingFile::getId, fileId)
                .set(MeetingFile::getParseStatus, status);
        if (errorMsg == null) {
            update.set(MeetingFile::getErrorMsg, null);
        } else {
            update.set(MeetingFile::getErrorMsg, errorMsg);
        }
        fileMapper.update(null, update);
    }

    private void updateFileStatusByTaskNo(String taskNo, String status, String errorMsg) {
        if (!StringUtils.hasText(taskNo)) {
            return;
        }
        var update = Wrappers.<MeetingFile>lambdaUpdate()
                .eq(MeetingFile::getTaskNo, taskNo)
                .set(MeetingFile::getParseStatus, status);
        if (errorMsg == null) {
            update.set(MeetingFile::getErrorMsg, null);
        } else {
            update.set(MeetingFile::getErrorMsg, errorMsg);
        }
        fileMapper.update(null, update);
    }

    private void markFileStatus(String taskNo, String status, String errorMsg) {
        if (!StringUtils.hasText(taskNo)) {
            return;
        }
        updateFileStatusByTaskNo(taskNo, status, errorMsg);
    }

    private void attachSource(AiMinutesJson json, String fileName) {
        if (json == null || !StringUtils.hasText(fileName)) {
            return;
        }
        if (json.getTopics() != null) {
            for (AiMinutesJson.Topic topic : json.getTopics()) {
                topic.setSourceFiles(mergeSource(topic.getSourceFiles(), fileName));
            }
        }
        if (json.getDecisions() != null) {
            for (AiMinutesJson.Decision decision : json.getDecisions()) {
                decision.setSourceFiles(mergeSource(decision.getSourceFiles(), fileName));
            }
        }
        if (json.getTodos() != null) {
            for (AiMinutesJson.TodoCandidate todo : json.getTodos()) {
                if (!StringUtils.hasText(todo.getSourceFile())) {
                    todo.setSourceFile(fileName);
                }
            }
        }
    }

    private List<String> mergeSource(List<String> sources, String fileName) {
        List<String> result = sources == null ? new ArrayList<>() : new ArrayList<>(sources);
        if (!result.contains(fileName)) {
            result.add(fileName);
        }
        return result;
    }

    private BatchSourceFile sourceFile(MeetingFile file, String status) {
        BatchSourceFile source = new BatchSourceFile();
        source.setFileId(file.getId());
        source.setFileName(file.getOriginalName());
        source.setCategory(file.getCategory());
        source.setStatus(status);
        return source;
    }

    private BatchSourceFile sourceFile(AiBatchItem item) {
        BatchSourceFile source = new BatchSourceFile();
        source.setFileId(item.getFileId());
        source.setFileName(item.getFileName());
        source.setCategory(item.getCategory());
        source.setStatus(item.getStatus());
        return source;
    }

    private List<UserRef> buildWhitelist(Meeting meeting) {
        Map<Long, UserRef> refs = new LinkedHashMap<>();
        if (meeting.getOrganizerId() != null) {
            SysUser organizer = userMapper.selectById(meeting.getOrganizerId());
            if (organizer != null) {
                refs.put(organizer.getId(), new UserRef(organizer.getId(), organizer.getName(), organizer.getAccount()));
            }
        }
        meetingService.participantUsers(meeting.getId())
                .forEach(user -> refs.putIfAbsent(user.getId(),
                        new UserRef(user.getId(), user.getName(), user.getAccount())));
        return new ArrayList<>(refs.values());
    }

    private void step(AiTask task, String status, String stage, int progress) {
        if (isCancelled(task.getTaskNo()) || Thread.currentThread().isInterrupted()) {
            throw new BizException("任务已手动终止");
        }
        task.setStatus(status);
        task.setStage(stage);
        task.setProgress(progress);
        taskMapper.updateById(task);
    }

    /** updateById 会忽略 null 字段，current_file 需要显式置空 */
    private void clearCurrentFile(AiTask task) {
        taskMapper.update(null, Wrappers.<AiTask>lambdaUpdate()
                .eq(AiTask::getId, task.getId())
                .set(AiTask::getCurrentFile, null));
    }
}
