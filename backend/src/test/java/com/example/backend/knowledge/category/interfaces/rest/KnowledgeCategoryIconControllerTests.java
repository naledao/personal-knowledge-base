package com.example.backend.knowledge.category.interfaces.rest;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.backend.knowledge.category.application.KnowledgeCategoryIconApplicationService;
import com.example.backend.knowledge.category.domain.model.KnowledgeCategoryIcon;
import java.util.NoSuchElementException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** 分类自定义图标 REST 控制器测试：验证 200、400 与 404 状态码。 */
class KnowledgeCategoryIconControllerTests {
    private KnowledgeCategoryIconApplicationService iconService;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        iconService = mock(KnowledgeCategoryIconApplicationService.class);
        mvc = MockMvcBuilders.standaloneSetup(new KnowledgeCategoryIconController(iconService)).build();
    }

    @Test
    void saveIconReturnsSavedIcon() throws Exception {
        String url = "data:image/png;base64,AAAA";
        when(iconService.save(3L, url)).thenReturn(new KnowledgeCategoryIcon(3L, url, null));
        mvc.perform(put("/api/categories/3/icon")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"dataUrl\":\"" + url + "\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.categoryId").value(3))
            .andExpect(jsonPath("$.iconDataUrl").value(url));
    }

    @Test
    void saveIconReturnsBadRequestWhenInvalid() throws Exception {
        when(iconService.save(3L, "bad")).thenThrow(new IllegalArgumentException("仅支持 PNG"));
        mvc.perform(put("/api/categories/3/icon")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"dataUrl\":\"bad\"}"))
            .andExpect(status().isBadRequest());
    }

    @Test
    void saveIconReturnsNotFoundWhenCategoryMissing() throws Exception {
        when(iconService.save(99L, "x")).thenThrow(new NoSuchElementException("分类不存在: 99"));
        mvc.perform(put("/api/categories/99/icon")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"dataUrl\":\"x\"}"))
            .andExpect(status().isNotFound());
    }

    @Test
    void deleteIconReturnsNullDataUrl() throws Exception {
        mvc.perform(delete("/api/categories/3/icon"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.categoryId").value(3))
            .andExpect(jsonPath("$.iconDataUrl").doesNotExist());
        verify(iconService).delete(3L);
    }

    @Test
    void deleteIconReturnsNotFoundWhenCategoryMissing() throws Exception {
        doThrow(new NoSuchElementException("分类不存在: 99")).when(iconService).delete(99L);
        mvc.perform(delete("/api/categories/99/icon"))
            .andExpect(status().isNotFound());
    }
}