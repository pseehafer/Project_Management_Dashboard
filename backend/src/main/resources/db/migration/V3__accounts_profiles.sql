-- ============================================================
-- V3: accounts and editable profiles
--
--   * company: only the name is required now. The profile page
--     lets users type a company name; the app finds the company
--     with that name or creates it. Address, business email and
--     field can be filled in later by a company-management page.
--   * user_avatar: profile pictures live in the database (one
--     row per user), so every profile (MySQL, h2, tests) works
--     without extra storage setup. JPEG/PNG/WebP up to 5 MB,
--     checked by the server (NFR-10).
--   * user.avatar_path: dropped, replaced by user_avatar.
-- ============================================================

ALTER TABLE `company` MODIFY `bus_address` VARCHAR(99) NULL;
ALTER TABLE `company` MODIFY `bus_email` VARCHAR(100) NULL;
ALTER TABLE `company` MODIFY `field` VARCHAR(99) NULL;

ALTER TABLE `user` DROP COLUMN `avatar_path`;


-- ------------------------------------------------------------
-- Table: user_avatar
-- updated_at has millisecond precision because the page adds it
-- to the picture URL (?v=...) so browsers fetch a new picture
-- right after it changes.
-- ------------------------------------------------------------
CREATE TABLE `user_avatar` (
  `user_id`    INT          NOT NULL,
  `content`    MEDIUMBLOB   NOT NULL,                          -- up to 16 MB; the app allows 5 MB
  `mime_type`  VARCHAR(20)  NOT NULL,                          -- image/jpeg, image/png or image/webp
  `updated_at` DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`user_id`),
  CONSTRAINT `fk_avatar_user`
    FOREIGN KEY (`user_id`) REFERENCES `user` (`id`)
    ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB;
