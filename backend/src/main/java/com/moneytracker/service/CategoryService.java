package com.moneytracker.service;

import com.moneytracker.common.ApiException;
import com.moneytracker.common.Ids;
import com.moneytracker.common.Texts;
import com.moneytracker.dto.CategoryDtos.CategoryInput;
import com.moneytracker.entity.Category;
import com.moneytracker.entity.CategoryKind;
import com.moneytracker.repository.CategoryRepository;
import com.moneytracker.security.AuthUser;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CategoryService {

    static final String NOT_FOUND = "카테고리를 찾을 수 없어요.";
    static final int MAX_KEYWORDS = 50;

    private final CategoryRepository categories;
    private final UserLock lock;

    public CategoryService(CategoryRepository categories, UserLock lock) {
        this.categories = categories;
        this.lock = lock;
    }

    record Valid(CategoryKind kind, String name, String icon, String color, List<String> keywords) {}

    private static Valid validate(CategoryInput in) {
        if (in == null) throw ApiException.badRequest(Inputs.CHECK_INPUT);
        CategoryKind kind = CategoryKind.parse(in.kind());
        if (kind == null) throw ApiException.badRequest(Inputs.CHECK_INPUT);
        String name = Inputs.name(in.name(), 30);
        String icon = in.icon() == null ? "📦" : Texts.trim(in.icon());
        if (icon.isEmpty() || icon.length() > 8) throw ApiException.badRequest("아이콘을 골라 주세요.");
        String color = Inputs.color(in.color(), "#94a3b8");
        List<String> keywords = Inputs.words(in.keywords(), 30, MAX_KEYWORDS,
            "키워드는 30자까지 쓸 수 있어요.", "키워드는 카테고리당 " + MAX_KEYWORDS + "개까지예요.");
        return new Valid(kind, name, icon, color, distinct(keywords));
    }

    /** The same word to the parser: case and spaces don't count (GS25, gs 25). */
    private static boolean sameWord(String a, String b) {
        return Texts.wordKey(a).equals(Texts.wordKey(b));
    }

    private static List<String> distinct(List<String> words) {
        Map<String, String> byKey = new LinkedHashMap<>();
        for (String word : words) byKey.putIfAbsent(Texts.wordKey(word), word);
        return List.copyOf(byKey.values());
    }

    static String clashMessage(String word, String ownerName) {
        return Texts.quoted(word, "은", "는") + " 이미 " + ownerName + " 키워드예요. 거기서 먼저 빼 주세요.";
    }

    /**
     * Keywords stay unique across a user's categories, ignoring case and spaces: the parser would tie
     * on a shared one. Returns the first clash, or null.
     */
    private String keywordClash(String userId, List<String> keywords, String selfId) {
        if (keywords.isEmpty()) return null;
        List<Category> all = categories.findByUserIdOrderBySortOrderAscCreatedAtAsc(userId);
        for (String word : keywords) {
            for (Category other : all) {
                if (other.getId().equals(selfId)) continue;
                if (other.getKeywords().stream().anyMatch(k -> sameWord(k, word))) return clashMessage(word, other.getName());
            }
        }
        return null;
    }

    @Transactional
    public String create(AuthUser user, CategoryInput in) {
        Valid v = validate(in);
        lock.acquire(user);
        String clash = keywordClash(user.id(), v.keywords(), null);
        if (clash != null) throw ApiException.badRequest(clash);
        int next = categories.nextSortOrder(user.id());
        Category category = Category.create(user.id(), v.kind(), v.name(), v.icon(), v.color(), v.keywords(), next);
        categories.save(category);
        return category.getId();
    }

    @Transactional
    public void update(AuthUser user, String id, CategoryInput in) {
        String categoryId = Ids.normalize(id);
        if (categoryId == null) throw ApiException.notFound(NOT_FOUND);
        Valid v = validate(in);
        lock.acquire(user);
        Category category = categories.findByIdAndUserId(categoryId, user.id())
            .orElseThrow(() -> ApiException.notFound(NOT_FOUND));
        if (category.getKind() != v.kind()) throw ApiException.badRequest("수입/지출 종류는 바꿀 수 없어요.");
        // Only new words: one it already has may equal another category's under today's rule (older data).
        List<String> added = v.keywords().stream()
            .filter(word -> category.getKeywords().stream().noneMatch(k -> sameWord(k, word))).toList();
        String clash = keywordClash(user.id(), added, categoryId);
        if (clash != null) throw ApiException.badRequest(clash);
        category.update(v.name(), v.icon(), v.color(), v.keywords());
    }

    /**
     * Adds one quick-entry keyword (an AI or inbox suggestion, or the categories screen).
     * A word another category owns is refused, as the categories screen does.
     */
    @Transactional
    public void addKeyword(AuthUser user, String id, String keyword) {
        String categoryId = Ids.normalize(id);
        if (categoryId == null) throw ApiException.notFound(NOT_FOUND);
        String word = Texts.trim(keyword);
        if (word.isEmpty() || word.length() > 30) throw ApiException.badRequest("키워드가 올바르지 않아요.");
        lock.acquire(user);
        List<Category> owned = categories.findByUserIdOrderBySortOrderAscCreatedAtAsc(user.id());
        Category category = owned.stream().filter(c -> c.getId().equals(categoryId)).findFirst()
            .orElseThrow(() -> ApiException.notFound(NOT_FOUND));
        if (category.getKeywords().stream().anyMatch(k -> sameWord(k, word))) return;
        for (Category other : owned) {
            if (other != category && other.getKeywords().stream().anyMatch(k -> sameWord(k, word))) {
                throw ApiException.badRequest(clashMessage(word, other.getName()));
            }
        }
        if (category.getKeywords().size() >= MAX_KEYWORDS) {
            throw ApiException.badRequest("키워드는 카테고리당 " + MAX_KEYWORDS + "개까지예요.");
        }
        category.addKeyword(word);
    }

    /** Its records become 미분류: the foreign key sets their category to null. */
    @Transactional
    public void delete(AuthUser user, String id) {
        String categoryId = Ids.normalize(id);
        if (categoryId == null) throw ApiException.notFound(NOT_FOUND);
        lock.acquire(user);
        Category category = categories.findByIdAndUserId(categoryId, user.id())
            .orElseThrow(() -> ApiException.notFound(NOT_FOUND));
        categories.delete(category);
    }
}
