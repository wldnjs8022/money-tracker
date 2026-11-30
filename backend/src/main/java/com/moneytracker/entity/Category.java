package com.moneytracker.entity;

import com.moneytracker.common.Ids;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import java.util.ArrayList;
import java.util.List;

/** An income or expense category. Its keywords map quick-entry text to it (커피 → 카페·간식). */
@Entity
@Table(name = "categories")
public class Category extends BaseEntity {

    @Column(name = "user_id", nullable = false, length = 36)
    private String userId;

    @Convert(converter = CategoryKind.JpaConverter.class)
    @Column(nullable = false, length = 10)
    private CategoryKind kind;

    @Column(nullable = false, length = 30)
    private String name;

    @Column(nullable = false, length = 16)
    private String icon;

    @Column(nullable = false, length = 7)
    private String color;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(nullable = false)
    private boolean archived;

    @ElementCollection
    @CollectionTable(name = "category_keywords", joinColumns = @JoinColumn(name = "category_id"))
    @OrderColumn(name = "position")
    @Column(name = "keyword", nullable = false, length = 30)
    private List<String> keywords = new ArrayList<>();

    protected Category() {}

    private Category(String id) {
        super(id);
    }

    public static Category create(
        String userId, CategoryKind kind, String name, String icon, String color, List<String> keywords, int sortOrder) {
        Category c = new Category(Ids.newId());
        c.userId = userId;
        c.kind = kind;
        c.name = name;
        c.icon = icon;
        c.color = color;
        c.keywords = new ArrayList<>(keywords);
        c.sortOrder = sortOrder;
        return c;
    }

    public void update(String name, String icon, String color, List<String> keywords) {
        this.name = name;
        this.icon = icon;
        this.color = color;
        this.keywords.clear();
        this.keywords.addAll(keywords);
    }

    public void addKeyword(String keyword) {
        keywords.add(keyword);
    }

    /** Guest merge: the category now belongs to the account, after the account's own categories. */
    public void moveTo(String userId, int sortOrder) {
        this.userId = userId;
        this.sortOrder = sortOrder;
    }

    public String getUserId() {
        return userId;
    }

    public CategoryKind getKind() {
        return kind;
    }

    public String getName() {
        return name;
    }

    public String getIcon() {
        return icon;
    }

    public String getColor() {
        return color;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public boolean isArchived() {
        return archived;
    }

    public List<String> getKeywords() {
        return keywords;
    }
}
