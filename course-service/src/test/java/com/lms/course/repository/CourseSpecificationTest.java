package com.lms.course.repository;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class CourseSpecificationTest {

    @Test
    void buildFilter_CreatesCompositeSpecificationSafely() {
        var spec = CourseSpecification.buildFilter(
                "Spring",
                "cat-1",
                "BEGINNER",
                BigDecimal.ZERO,
                new BigDecimal("1000000")
        );
        assertNotNull(spec);
    }

    @Test
    void buildFilter_HandlesNullAndBlankFiltersSafely() {
        var spec = CourseSpecification.buildFilter("   ", null, "", null, null);
        assertNotNull(spec);
    }
}
