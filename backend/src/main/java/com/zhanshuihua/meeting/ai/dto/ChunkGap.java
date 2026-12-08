package com.zhanshuihua.meeting.ai.dto;

/**
 * 分块抽取缺口：第几块失败了、总共几块、为什么失败。
 *
 * 单块抽取失败不应该让整个任务失败，所以缺口单独记下来，
 * 落库后由前端在纪要里提示「这几段没处理到」，而不是静默少内容。
 */
public record ChunkGap(int chunkIndex, int total, String errorMsg) {
}
