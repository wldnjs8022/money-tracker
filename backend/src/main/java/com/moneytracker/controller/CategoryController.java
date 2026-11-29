package com.moneytracker.controller;

import com.moneytracker.dto.CategoryDtos.CategoryInput;
import com.moneytracker.dto.CategoryDtos.CategoryView;
import com.moneytracker.dto.CategoryDtos.KeywordInput;
import com.moneytracker.dto.TransactionDtos.IdResponse;
import com.moneytracker.security.AuthUser;
import com.moneytracker.service.CategoryService;
import com.moneytracker.service.LedgerQueryService;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/categories")
public class CategoryController {

    private final CategoryService categories;
    private final LedgerQueryService queries;

    public CategoryController(CategoryService categories, LedgerQueryService queries) {
        this.categories = categories;
        this.queries = queries;
    }

    @GetMapping
    public List<CategoryView> list(@AuthenticationPrincipal AuthUser user) {
        return queries.categories(user);
    }

    @GetMapping("/usual")
    public Map<String, Long> usual(@AuthenticationPrincipal AuthUser user, @RequestParam String month) {
        return queries.categoryUsual(user, LedgerQueryService.requireMonth(month));
    }

    @PostMapping
    public IdResponse create(@AuthenticationPrincipal AuthUser user, @RequestBody CategoryInput body) {
        return new IdResponse(categories.create(user, body));
    }

    @PutMapping("/{id}")
    public ResponseEntity<Void> update(
        @AuthenticationPrincipal AuthUser user, @PathVariable String id, @RequestBody CategoryInput body) {
        categories.update(user, id, body);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/keywords")
    public ResponseEntity<Void> addKeyword(
        @AuthenticationPrincipal AuthUser user, @PathVariable String id, @RequestBody KeywordInput body) {
        categories.addKeyword(user, id, body.keyword());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal AuthUser user, @PathVariable String id) {
        categories.delete(user, id);
        return ResponseEntity.noContent().build();
    }
}
