package com.example.backend.knowledge.read.interfaces.rest;

import com.example.backend.knowledge.category.application.KnowledgeCategoryApplicationService;
import com.example.backend.knowledge.category.application.KnowledgeCategoryIconApplicationService;
import com.example.backend.knowledge.category.domain.model.KnowledgeCategory;
import com.example.backend.knowledge.question.application.KnowledgeQuestionApplicationService;
import com.example.backend.knowledge.question.application.dto.QuestionNeighbors;
import com.example.backend.knowledge.question.application.dto.RandomQuestion;
import com.example.backend.knowledge.question.application.dto.RandomWeightStats;
import com.example.backend.knowledge.question.domain.model.KnowledgeQuestion;
import com.example.backend.knowledge.shared.domain.model.PageRequest;
import com.example.backend.knowledge.shared.domain.model.PagedResult;
import com.example.backend.knowledge.topic.application.KnowledgeTopicApplicationService;
import com.example.backend.knowledge.topic.domain.model.KnowledgeTopic;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 网站知识接口：列表使用数据库分页，详情通过主键查询，并提供轻量星标与置顶开关。 */
@RestController
@RequestMapping("/api")
public class KnowledgeReadController {
    private final KnowledgeCategoryApplicationService categories;
    private final KnowledgeCategoryIconApplicationService categoryIcons;
    private final KnowledgeTopicApplicationService topics;
    private final KnowledgeQuestionApplicationService questions;

    public KnowledgeReadController(KnowledgeCategoryApplicationService categories,
                                   KnowledgeCategoryIconApplicationService categoryIcons,
                                   KnowledgeTopicApplicationService topics,
                                   KnowledgeQuestionApplicationService questions) {
        this.categories = categories;
        this.categoryIcons = categoryIcons;
        this.topics = topics;
        this.questions = questions;
    }

    /** 分类 REST 响应：附加可空的自定义图标 Data URL，避免污染领域模型与 MCP 返回体。 */
    public record CategoryResponse(Long id, String name, String description, int sortOrder,
                                   LocalDateTime createdAt, LocalDateTime updatedAt, String iconDataUrl) {
        public static CategoryResponse from(KnowledgeCategory category, String iconDataUrl) {
            return new CategoryResponse(category.id(), category.name(), category.description(),
                category.sortOrder(), category.createdAt(), category.updatedAt(), iconDataUrl);
        }
    }

    public record StarRequest(Boolean starred) { }
    public record PinRequest(Boolean pinned) { }

    /** 分类列表：默认第一页6条，最多6条，并批量附带自定义图标。 */
    @GetMapping("/categories")
    public PagedResult<CategoryResponse> listCategories(@RequestParam(required = false) Integer pageNum,
                                                        @RequestParam(required = false) Integer pageSize) {
        PagedResult<KnowledgeCategory> page = categories.list(PageRequest.of(pageNum, pageSize));
        List<Long> ids = page.items().stream().map(KnowledgeCategory::id).toList();
        Map<Long, String> icons = categoryIcons.findDataUrls(ids);
        List<CategoryResponse> items = page.items().stream()
            .map(category -> CategoryResponse.from(category, icons.get(category.id())))
            .toList();
        return new PagedResult<>(page.pageNum(), page.pageSize(), page.total(), page.pages(), page.hasNext(), items);
    }

    /** 分类详情：附带可空的自定义图标 Data URL。 */
    @GetMapping("/categories/{id}")
    public CategoryResponse getCategory(@PathVariable long id) {
        KnowledgeCategory category = categories.get(id);
        return CategoryResponse.from(category, categoryIcons.findDataUrl(id));
    }

    /** 可按分类筛选专题，保持分页与筛选同时在数据库执行。 */
    @GetMapping("/topics")
    public PagedResult<KnowledgeTopic> listTopics(@RequestParam(required = false) Long categoryId,
                                                   @RequestParam(required = false) Integer pageNum,
                                                   @RequestParam(required = false) Integer pageSize) {
        return topics.list(categoryId, PageRequest.of(pageNum, pageSize));
    }

    /** 通过专题 ID 查询单条数据。 */
    @GetMapping("/topics/{id}")
    public KnowledgeTopic getTopic(@PathVariable long id) {
        return topics.get(id);
    }

    /** 可按专题、条目类型、标签、星标与排序方式筛选知识条目，单页最多6条。 */
    @GetMapping("/questions")
    public PagedResult<KnowledgeQuestion> listQuestions(@RequestParam(required = false) Long topicId,
                                                         @RequestParam(required = false) String entryType,
                                                         @RequestParam(required = false) String tag,
                                                         @RequestParam(required = false) Boolean starred,
                                                         @RequestParam(required = false) String sort,
                                                         @RequestParam(required = false) Integer pageNum,
                                                         @RequestParam(required = false) Integer pageSize) {
        boolean hasSort = sort != null && !sort.isBlank();
        if (entryType == null && tag == null && starred == null && !hasSort) {
            return questions.list(topicId, PageRequest.of(pageNum, pageSize));
        }
        return questions.list(topicId, entryType, tag, starred, sort, PageRequest.of(pageNum, pageSize));
    }

    /** 条目详情按 ID 查询，避免下载全部 HTML 正文。 */
    @GetMapping("/questions/{id}")
    public KnowledgeQuestion getQuestion(@PathVariable long id) {
        return questions.get(id);
    }

    /** 提供跨页的上一篇与下一篇导航信息。 */
    @GetMapping("/questions/{id}/neighbors")
    public QuestionNeighbors questionNeighbors(@PathVariable long id) {
        return questions.neighbors(id);
    }

    /** 随手回顾：按方案 B 反比加权随机抽取一篇条目主键，并递增命中条目权重。 */
    @GetMapping("/questions/random")
    public RandomQuestion randomQuestion(@RequestParam(required = false) Long excludeId) {
        return questions.random(excludeId);
    }

    /** 查询全库随手回顾权重统计信息。 */
    @GetMapping("/questions/random/stats")
    public RandomWeightStats randomWeightStats() {
        return questions.randomWeightStats();
    }

    /** 将全库随手回顾权重重置为统一初始值 1。 */
    @PostMapping("/questions/random/weights/reset")
    public RandomWeightStats resetRandomWeights() {
        return questions.resetRandomWeights();
    }

    private static final Pattern STARRED_FIELD = Pattern.compile("\"starred\"\\s*:\\s*(true|false)");
    private static final Pattern PINNED_FIELD = Pattern.compile("\"pinned\"\\s*:\\s*(true|false)");

    /** 轻量切换或设置星标收藏（兼容无请求体、JSON 与安卓代理 PATCH 请求）。 */
    @PatchMapping({"/questions/{id}/star", "/knowledge/questions/{id}/star"})
    public KnowledgeQuestion toggleStar(@PathVariable long id,
                                        @RequestParam(required = false) Boolean starred,
                                        HttpServletRequest request) {
        Boolean target = starred != null ? starred : readBooleanField(request, STARRED_FIELD);
        return questions.toggleStar(id, target);
    }

    /** 轻量切换或设置专题置顶（兼容无请求体、JSON 与安卓代理 PATCH 请求）。 */
    @PatchMapping({"/questions/{id}/pin", "/knowledge/questions/{id}/pin"})
    public KnowledgeQuestion togglePin(@PathVariable long id,
                                       @RequestParam(required = false) Boolean pinned,
                                       HttpServletRequest request) {
        Boolean target = pinned != null ? pinned : readBooleanField(request, PINNED_FIELD);
        return questions.togglePin(id, target);
    }

    private static Boolean readBooleanField(HttpServletRequest request, Pattern pattern) {
        if (request == null) return null;
        try {
            byte[] raw = request.getInputStream().readAllBytes();
            if (raw.length == 0) return null;
            String body = new String(raw, StandardCharsets.UTF_8);
            Matcher matcher = pattern.matcher(body);
            return matcher.find() ? Boolean.valueOf(matcher.group(1)) : null;
        } catch (IOException ignored) {
            return null;
        }
    }

    /** 非法参数统一返回 HTTP 400。 */
    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail invalidArgument(IllegalArgumentException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    /** 不存在的分类、专题或条目返回 HTTP 404。 */
    @ExceptionHandler(NoSuchElementException.class)
    public ProblemDetail notFound(NoSuchElementException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
    }
}
