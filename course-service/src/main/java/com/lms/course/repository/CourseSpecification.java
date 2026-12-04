package com.lms.course.repository;

import com.lms.course.entity.Course;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;

/**
 * Specification xây dựng truy vấn lọc khóa học động phía server.
 */
public final class CourseSpecification {

    private CourseSpecification() {
        throw new UnsupportedOperationException("Utility class cannot be instantiated.");
    }

    public static Specification<Course> notDeleted() {
        return (root, query, cb) -> cb.isFalse(root.get("deleted"));
    }

    public static Specification<Course> hasKeyword(String keyword) {
        return (root, query, cb) -> {
            if (keyword == null || keyword.isBlank()) {
                return cb.conjunction();
            }
            String pattern = "%" + keyword.trim().toLowerCase() + "%";
            return cb.or(
                    cb.like(cb.lower(root.get("title")), pattern),
                    cb.like(cb.lower(root.get("description")), pattern)
            );
        };
    }

    public static Specification<Course> hasCategoryId(String categoryId) {
        return (root, query, cb) -> {
            if (categoryId == null || categoryId.isBlank()) {
                return cb.conjunction();
            }
            return cb.equal(root.get("category").get("id"), categoryId.trim());
        };
    }

    public static Specification<Course> hasLevel(String level) {
        return (root, query, cb) -> {
            if (level == null || level.isBlank()) {
                return cb.conjunction();
            }
            return cb.equal(cb.upper(root.get("level")), level.trim().toUpperCase());
        };
    }

    public static Specification<Course> priceGreaterThanOrEqual(BigDecimal minPrice) {
        return (root, query, cb) -> minPrice == null
                ? cb.conjunction()
                : cb.greaterThanOrEqualTo(root.get("basePrice"), minPrice);
    }

    public static Specification<Course> priceLessThanOrEqual(BigDecimal maxPrice) {
        return (root, query, cb) -> maxPrice == null
                ? cb.conjunction()
                : cb.lessThanOrEqualTo(root.get("basePrice"), maxPrice);
    }

    public static Specification<Course> buildFilter(
            String keyword,
            String categoryId,
            String level,
            BigDecimal minPrice,
            BigDecimal maxPrice) {
        return Specification.where(notDeleted())
                .and(hasKeyword(keyword))
                .and(hasCategoryId(categoryId))
                .and(hasLevel(level))
                .and(priceGreaterThanOrEqual(minPrice))
                .and(priceLessThanOrEqual(maxPrice));
    }
}
