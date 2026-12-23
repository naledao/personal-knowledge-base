package com.example.backend.knowledge.study.interfaces.rest;

import com.example.backend.knowledge.study.application.StudyProfileManagementService;
import com.example.backend.knowledge.study.application.StudyProfileManagementService.SaveStudyProfileCommand;
import com.example.backend.knowledge.study.application.StudyProfileManagementService.ScopeWeightSummary;
import com.example.backend.knowledge.study.application.StudyProfileManagementService.StudyProfileDetail;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** 学习与出题画像 REST 控制器：供前端配置页面管理多套学习画像与出题范围权重。 */
@RestController
@RequestMapping("/api/study-profiles")
public class StudyProfileController {
    private final StudyProfileManagementService managementService;

    public StudyProfileController(StudyProfileManagementService managementService) {
        this.managementService = managementService;
    }

    /** 保存或更新画像的请求体。 */
    public record SaveStudyProfileRequest(
            String name,
            Boolean isDefault,
            String scopeSource,
            List<String> topics,
            String techStackRule,
            String explainStyleRule,
            String quizPhrasingPreference,
            String postQuizAction) {
    }

    /** 重置出题范围权重的可选请求体。 */
    public record ResetScopeWeightsRequest(String scopeSource) { }

    /** 查询全部学习画像完整配置。 */
    @GetMapping
    public List<StudyProfileDetail> listProfiles() {
        return managementService.listDetails();
    }

    /** 查询指定学习画像详情。 */
    @GetMapping("/{profileCode}")
    public StudyProfileDetail getProfile(@PathVariable String profileCode) {
        return managementService.getDetail(profileCode);
    }

    /** 新建或更新指定学习画像。 */
    @PutMapping("/{profileCode}")
    public StudyProfileDetail saveProfile(
            @PathVariable String profileCode,
            @RequestBody SaveStudyProfileRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        return managementService.save(new SaveStudyProfileCommand(
                profileCode,
                request.name(),
                request.isDefault(),
                request.scopeSource(),
                request.topics(),
                request.techStackRule(),
                request.explainStyleRule(), request.quizPhrasingPreference(), request.postQuizAction()));
    }

    /** 将指定学习画像设为默认激活画像。 */
    @PostMapping("/{profileCode}/default")
    public StudyProfileDetail setDefaultProfile(@PathVariable String profileCode) {
        return managementService.setDefault(profileCode);
    }

    /** 删除指定学习画像（至少保留一个）。 */
    @DeleteMapping("/{profileCode}")
    public ResponseEntity<Void> deleteProfile(@PathVariable String profileCode) {
        managementService.delete(profileCode);
        return ResponseEntity.noContent().build();
    }

    /** 查询指定学习画像当前出题范围的权重分布与实时抽中概率。 */
    @GetMapping("/{profileCode}/weights")
    public ScopeWeightSummary getScopeWeights(
            @PathVariable String profileCode,
            @RequestParam(required = false) String scopeSource) {
        return managementService.getScopeWeights(profileCode, scopeSource);
    }

    /** 将指定学习画像出题范围的权重重置为初始值 1。 */
    @PostMapping("/{profileCode}/weights/reset")
    public ScopeWeightSummary resetScopeWeights(
            @PathVariable String profileCode,
            @RequestBody(required = false) ResetScopeWeightsRequest request) {
        String scopeSource = request == null ? null : request.scopeSource();
        return managementService.resetScopeWeights(profileCode, scopeSource);
    }

    /** 参数校验失败时返回 400 ProblemDetail。 */
    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleBadRequest(IllegalArgumentException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    /** 业务状态冲突（如删除最后一个画像）时返回 409 ProblemDetail。 */
    @ExceptionHandler(IllegalStateException.class)
    public ProblemDetail handleConflict(IllegalStateException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
    }
}