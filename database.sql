-- ------------------------------------------------------------
-- Database: project_management
-- ------------------------------------------------------------

CREATE DATABASE IF NOT EXISTS `project_management`
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

USE `project_management`;


-- ------------------------------------------------------------
-- Table: user
-- ------------------------------------------------------------
CREATE TABLE `user` (
  `id`       INT(11)      NOT NULL AUTO_INCREMENT,
  `name`     VARCHAR(99)  NOT NULL,
  `bio`      VARCHAR(500)          DEFAULT NULL,
  `email`    VARCHAR(100) NOT NULL,
  `username` VARCHAR(25)  NOT NULL,
  `company`  VARCHAR(50)           DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_user_email` (`email`),
  UNIQUE KEY `uq_user_username` (`username`)
) 

-- ------------------------------------------------------------
-- Table: project
-- ------------------------------------------------------------
CREATE TABLE `project` (
  `id`          INT(11)      NOT NULL AUTO_INCREMENT,
  `name`        VARCHAR(50)  NOT NULL,
  `description` VARCHAR(100)          DEFAULT NULL,
  `date`        DATE                  DEFAULT NULL,
  `visibility`  TINYINT(1)   NOT NULL DEFAULT 0,
  `folder`      VARCHAR(200)          DEFAULT NULL,
  `user_id`     INT(11)      NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_project_name` (`name`),
  KEY `idx_project_user_id` (`user_id`),
  CONSTRAINT `fk_project_user`
    FOREIGN KEY (`user_id`) REFERENCES `user` (`id`)
    ON DELETE CASCADE
    ON UPDATE CASCADE
) 

-- ------------------------------------------------------------
-- Table: task
-- ------------------------------------------------------------
CREATE TABLE `task` (
  `id`          INT(11)       NOT NULL AUTO_INCREMENT,
  `name`        VARCHAR(50)   NOT NULL,
  `description` VARCHAR(1000)          DEFAULT NULL,
  `progress`    INT(3)        NOT NULL DEFAULT 0,
  `proj_id`     INT(11)       NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_task_proj_id` (`proj_id`),
  CONSTRAINT `fk_task_project`
    FOREIGN KEY (`proj_id`) REFERENCES `project` (`id`)
    ON DELETE CASCADE
    ON UPDATE CASCADE
) 

-- --------------------------------------------------------------
-- Table: comment
-- --------------------------------------------------------------
CREATE TABLE `comment` (
  `id`         INT(11)       NOT NULL AUTO_INCREMENT,
  `body`       VARCHAR(2000) NOT NULL,
  `created_at` DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME      DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  `task_id`    INT(11)       NOT NULL,
  `user_id`    INT(11)       DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_comment_task_created` (`task_id`, `created_at`),
  KEY `idx_comment_user_id` (`user_id`),
  CONSTRAINT `fk_comment_task` FOREIGN KEY (`task_id`) REFERENCES `task` (`id`)
    ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `fk_comment_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`)
    ON DELETE SET NULL ON UPDATE CASCADE
)


-- -------------------------------------------------------------------
-- Table: company
-- -------------------------------------------------------------------
CREATE TABLE `company` (
  `id`          INT(11)      NOT NULL AUTO_INCREMENT,
  `name`        VARCHAR(99)  NOT NULL,
  `bus_address` VARCHAR(99)  NOT NULL,
  `bus_email`   VARCHAR(100) NOT NULL,
  `field`       VARCHAR(99)  NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_company_bus_email` (`bus_email`)
)



  
  
  
