CREATE INDEX idx_courses_catalog_filter ON courses (is_deleted, status, category_id, base_price);
CREATE INDEX idx_courses_level ON courses (level);
