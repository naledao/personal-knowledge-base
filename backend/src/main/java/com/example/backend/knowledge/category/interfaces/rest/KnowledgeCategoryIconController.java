package com.example.backend.knowledge.category.interfaces.rest;

import com.example.backend.knowledge.category.application.KnowledgeCategoryIconApplicationService;
import com.example.backend.knowledge.category.domain.model.KnowledgeCategoryIcon;
import java.util.NoSuchElementException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 知识分类自定义图标 REST 接口：仅管理图标上传/替换与恢复默认，不改变分类领域模型与 MCP 工具。 */
@RestController
@RequestMapping("/api/categories/{id}/icon")
public class KnowledgeCategoryIconController {
    private final KnowledgeCategoryIconApplicationService iconService;

    public KnowledgeCategoryIconController(KnowledgeCategoryIconApplicationService iconService) {
        this.iconService = iconService;
    }

    public record SaveCategoryIconRequest(String dataUrl) { }
    public record CategoryIconResponse(long categoryId, String iconDataUrl) { }

    /** 上传或替换指定分类的自定义图标（128x128 PNG Data URL）。 */
    @PutMapping
    public CategoryIconResponse saveIcon(@PathVariable long id,
                                         @RequestBody(required = false) SaveCategoryIconRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        KnowledgeCategoryIcon saved = iconService.save(id, request.dataUrl());
        return new CategoryIconResponse(saved.categoryId(), saved.dataUrl());
    }

    /** 删除指定分类的自定义图标，恢复默认匹配图标。 */
    @DeleteMapping
    public CategoryIconResponse deleteIcon(@PathVariable long id) {
        iconService.delete(id);
        return new CategoryIconResponse(id, null);
    }

    @ExceptionHandler({IllegalArgumentException.class, HttpMessageNotReadableException.class})
    public ProblemDetail badRequest(Exception ex) {
        String detail = ex instanceof HttpMessageNotReadableException ? "请求体 JSON 格式无效" : ex.getMessage();
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, detail);
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ProblemDetail notFound(NoSuchElementException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
    }
}