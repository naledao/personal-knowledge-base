package com.example.backend.knowledge.search.interfaces.rest;

import com.example.backend.knowledge.search.application.HotSearchKeywordService;
import com.example.backend.knowledge.search.application.KnowledgeSearchResult;
import com.example.backend.knowledge.search.application.KnowledgeSearchService;
import com.example.backend.knowledge.search.application.SmartSearchService;
import com.example.backend.knowledge.search.domain.model.SearchMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 知识搜索只读接口：支持普通关键词搜索、精确 ID 搜索及按条目类型/标签/星标组合过滤。 */
@RestController
@RequestMapping("/api")
public class KnowledgeSearchController {
    private static final Logger log = LoggerFactory.getLogger(KnowledgeSearchController.class);

    private final KnowledgeSearchService searchService;
    private final HotSearchKeywordService hotKeywordService;
    private final SmartSearchService smartSearchService;

    public KnowledgeSearchController(KnowledgeSearchService searchService, HotSearchKeywordService hotKeywordService) {
        this(searchService, hotKeywordService, null);
    }

    @Autowired
    public KnowledgeSearchController(KnowledgeSearchService searchService, HotSearchKeywordService hotKeywordService,
                                     SmartSearchService smartSearchService) {
        this.smartSearchService = smartSearchService;
        this.searchService = searchService;
        this.hotKeywordService = hotKeywordService;
    }

    @GetMapping("/search")
    public KnowledgeSearchResult search(@RequestParam("q") String keyword,
                                        @RequestParam(defaultValue = "keyword") String mode,
                                        @RequestParam(defaultValue = "all") String type,
                                        @RequestParam(required = false) String entryType,
                                        @RequestParam(required = false) String tag,
                                        @RequestParam(required = false) Boolean starred,
                                        @RequestParam(defaultValue = "1") int page,
                                        @RequestParam(defaultValue = "10") int size) {
        if (SearchMode.fromValue(mode) == SearchMode.SMART) {
            return smartSearchService.search(keyword, entryType, tag, starred, page, size);
        }
        KnowledgeSearchResult result = (entryType == null && tag == null && starred == null)
                ? searchService.search(keyword, mode, type, page, size)
                : searchService.search(keyword, mode, type, entryType, tag, starred, page, size);
        recordHotKeyword(result);
        return result;
    }

    private void recordHotKeyword(KnowledgeSearchResult result) {
        if (!"keyword".equals(result.mode()) || result.counts().all() == 0 || result.page() != 1 || !"all".equals(result.type())) {
            return;
        }
        try {
            hotKeywordService.recordSearch(result.keyword());
        } catch (RuntimeException ex) {
            log.warn("记录热门搜索词失败: {}", result.keyword(), ex);
        }
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleInvalidArgument(IllegalArgumentException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
    }
}
