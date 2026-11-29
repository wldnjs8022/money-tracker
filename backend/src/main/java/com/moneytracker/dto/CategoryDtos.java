package com.moneytracker.dto;

import java.util.List;

public final class CategoryDtos {

    private CategoryDtos() {}

    public record CategoryView(
        String id,
        String kind,
        String name,
        String icon,
        String color,
        List<String> keywords,
        int sortOrder,
        long txnCount) {}

    public record CategoryInput(String kind, String name, String icon, String color, List<String> keywords) {}

    public record KeywordInput(String keyword) {}
}
