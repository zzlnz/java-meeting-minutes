package com.zhanshuihua.meeting.search;

import com.zhanshuihua.meeting.common.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/search")
@RequiredArgsConstructor
public class SearchController {

    private final SearchService searchService;

    @GetMapping
    public Result<Map<String, Object>> search(@RequestParam(required = false, defaultValue = "") String keyword,
                                               @RequestParam(defaultValue = "5") int limit) {
        return Result.ok(searchService.search(keyword, limit));
    }
}
