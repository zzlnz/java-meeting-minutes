package com.zhanshuihua.meeting.search;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 跨会议检索：会议标题、纪要、待办、转写全文。
 */
@Service
@RequiredArgsConstructor
public class SearchService {

    private final JdbcTemplate jdbc;

    public Map<String, Object> search(String keyword, int limit) {
        Map<String, Object> data = new LinkedHashMap<>();
        if (!StringUtils.hasText(keyword)) {
            data.put("meetings", List.of());
            data.put("minutes", List.of());
            data.put("todos", List.of());
            data.put("files", List.of());
            return data;
        }
        String kw = keyword.trim();
        String like = "%" + kw.replace("%", "\\%").replace("_", "\\_") + "%";
        int size = Math.max(1, Math.min(limit, 20));

        data.put("meetings", jdbc.query(
                "SELECT id, title, status, start_time AS startTime FROM meeting "
                        + "WHERE title LIKE ? ORDER BY start_time DESC LIMIT ?",
                (rs, i) -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("type", "meeting");
                    item.put("id", rs.getLong("id"));
                    item.put("meetingId", rs.getLong("id"));
                    item.put("title", rs.getString("title"));
                    item.put("status", rs.getString("status"));
                    item.put("time", rs.getString("startTime"));
                    return item;
                }, like, size));

        data.put("minutes", jdbc.query(
                "SELECT mm.id, mm.meeting_id, mm.summary, mm.confirm_status, m.title "
                        + "FROM meeting_minutes mm JOIN meeting m ON m.id = mm.meeting_id "
                        + "WHERE mm.summary LIKE ? OR mm.topics LIKE ? OR mm.decisions LIKE ? "
                        + "ORDER BY mm.updated_at DESC LIMIT ?",
                (rs, i) -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("type", "minutes");
                    item.put("id", rs.getLong("id"));
                    item.put("meetingId", rs.getLong("meeting_id"));
                    item.put("title", rs.getString("title"));
                    item.put("snippet", snippet(rs.getString("summary"), kw));
                    item.put("status", rs.getString("confirm_status"));
                    return item;
                }, like, like, like, size));

        data.put("todos", jdbc.query(
                "SELECT t.id, t.content, t.meeting_id, t.status, t.dispatch_status, m.title "
                        + "FROM todo_item t LEFT JOIN meeting m ON m.id = t.meeting_id "
                        + "WHERE t.content LIKE ? ORDER BY t.updated_at DESC LIMIT ?",
                (rs, i) -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("type", "todo");
                    item.put("id", rs.getLong("id"));
                    item.put("meetingId", rs.getObject("meeting_id"));
                    item.put("title", rs.getString("title"));
                    item.put("snippet", rs.getString("content"));
                    item.put("status", rs.getString("status"));
                    item.put("dispatchStatus", rs.getString("dispatch_status"));
                    return item;
                }, like, size));

        data.put("files", jdbc.query(
                "SELECT f.id, f.meeting_id, f.original_name, f.content, m.title "
                        + "FROM meeting_file f JOIN meeting m ON m.id = f.meeting_id "
                        + "WHERE f.content LIKE ? ORDER BY f.updated_at DESC LIMIT ?",
                (rs, i) -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("type", "file");
                    item.put("id", rs.getLong("id"));
                    item.put("meetingId", rs.getLong("meeting_id"));
                    item.put("title", rs.getString("original_name"));
                    item.put("meetingTitle", rs.getString("title"));
                    item.put("snippet", snippet(rs.getString("content"), kw));
                    return item;
                }, like, size));

        return data;
    }

    private String snippet(String text, String kw) {
        if (text == null || text.isBlank()) {
            return "";
        }
        int idx = text.toLowerCase().indexOf(kw.toLowerCase());
        if (idx < 0) {
            return text.length() > 90 ? text.substring(0, 90) + "…" : text;
        }
        int start = Math.max(0, idx - 36);
        int end = Math.min(text.length(), idx + kw.length() + 54);
        return (start > 0 ? "…" : "") + text.substring(start, end).replaceAll("\\s+", " ")
                + (end < text.length() ? "…" : "");
    }
}
