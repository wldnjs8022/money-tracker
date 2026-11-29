package com.moneytracker.repository;

import com.moneytracker.entity.Category;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CategoryRepository extends JpaRepository<Category, String> {

    Optional<Category> findByIdAndUserId(String id, String userId);

    List<Category> findByUserIdOrderBySortOrderAscCreatedAtAsc(String userId);

    @Query("select coalesce(max(c.sortOrder), -1) + 1 from Category c where c.userId = :userId")
    int nextSortOrder(@Param("userId") String userId);
}
