package com.lms.iam.controller;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;

import static org.junit.jupiter.api.Assertions.*;

class DevControllerSecurityTest {

    @Test
    void devControllerRequiresBothDevProfileAndExplicitProperty() {
        Profile profileAnnotation = DevController.class.getAnnotation(Profile.class);
        assertNotNull(profileAnnotation, "DevController phải có @Profile");
        assertArrayEquals(new String[]{"dev"}, profileAnnotation.value());

        ConditionalOnProperty conditional = DevController.class.getAnnotation(ConditionalOnProperty.class);
        assertNotNull(conditional, "DevController phải được khóa bằng @ConditionalOnProperty");
        assertArrayEquals(new String[]{"app.dev-endpoints.enabled"}, conditional.name());
        assertEquals("true", conditional.havingValue());
        assertFalse(conditional.matchIfMissing(), "DevController phải mặc định tắt nếu không cấu hình");
    }
}
