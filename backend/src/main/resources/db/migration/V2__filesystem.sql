-- ============================================================
-- V2: in-app filesystem
--
-- The proposal's layout was fixed (project / user / task / file),
-- which task_file hard-coded. Members now build their own folder
-- tree inside each project, so:
--   * task_file      -> replaced by folder + project_file
--   * project.folder -> dropped; the tree lives in the DB and file
--                       contents are stored on disk by random ID
--
-- Each user's top level is the list of projects they belong to
-- (project_member); each project has exactly one root folder.
-- ============================================================

DROP TABLE `task_file`;

ALTER TABLE `project` DROP COLUMN `folder`;


-- ------------------------------------------------------------
-- Table: folder
-- Adjacency list: every folder points at its parent. The root
-- folder of a project has parent_id = NULL.
--
-- root_project_id is set (= project_id) only on the root folder.
-- Its UNIQUE index guarantees a project can never get two roots,
-- even if two requests try to create it at the same moment.
--
-- The UI shows project.name for the root, so renaming a project
-- needs no change here.
-- ------------------------------------------------------------
CREATE TABLE `folder` (
  `id`              INT          NOT NULL AUTO_INCREMENT,
  `project_id`      INT          NOT NULL,
  `parent_id`       INT                   DEFAULT NULL,
  `root_project_id` INT                   DEFAULT NULL,
  `name`            VARCHAR(255) NOT NULL,
  `created_by`      INT                   DEFAULT NULL,
  `created_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_folder_name_in_parent` (`parent_id`, `name`),   -- no two subfolders with one name
  UNIQUE KEY `uq_folder_one_root`       (`root_project_id`),
  KEY `idx_folder_project_id` (`project_id`),
  KEY `idx_folder_created_by` (`created_by`),
  CONSTRAINT `fk_folder_project`
    FOREIGN KEY (`project_id`) REFERENCES `project` (`id`)
    ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `fk_folder_parent`                                  -- deleting a folder deletes its subfolders
    FOREIGN KEY (`parent_id`) REFERENCES `folder` (`id`)
    ON DELETE CASCADE,
  CONSTRAINT `fk_folder_created_by`
    FOREIGN KEY (`created_by`) REFERENCES `user` (`id`)
    ON DELETE SET NULL ON UPDATE CASCADE
) ENGINE=InnoDB;


-- ------------------------------------------------------------
-- Table: project_file
-- One row per stored file. The bytes live on the server at
--   <app.files.storage-root>/<project_id>/<storage_key>
-- so user-typed names never become real disk paths, and rename /
-- move are just UPDATEs.
--
-- task_id is the optional attachment to a Kanban task. While that
-- task is in_progress, only its assignee may rename / move /
-- delete / detach the file (app logic in AccessPolicy).
--
-- copied_from_id records "make my own copy" (proposal, To Do).
-- project_id duplicates folder.project_id so membership checks
-- and project export are a single lookup.
-- ------------------------------------------------------------
CREATE TABLE `project_file` (
  `id`             INT          NOT NULL AUTO_INCREMENT,
  `project_id`     INT          NOT NULL,
  `folder_id`      INT          NOT NULL,
  `task_id`        INT                   DEFAULT NULL,
  `name`           VARCHAR(255) NOT NULL,
  `storage_key`    CHAR(36)     NOT NULL,                        -- random UUID, the file name on disk
  `mime_type`      VARCHAR(100)          DEFAULT NULL,
  `size_bytes`     BIGINT       NOT NULL DEFAULT 0,
  `copied_from_id` INT                   DEFAULT NULL,
  `uploaded_by`    INT                   DEFAULT NULL,
  `created_at`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_file_name_in_folder` (`folder_id`, `name`),     -- no duplicate names in one folder
  UNIQUE KEY `uq_file_storage_key`    (`storage_key`),
  KEY `idx_file_project_id`     (`project_id`),
  KEY `idx_file_task_id`        (`task_id`),
  KEY `idx_file_copied_from_id` (`copied_from_id`),
  KEY `idx_file_uploaded_by`    (`uploaded_by`),
  CONSTRAINT `fk_file_project`
    FOREIGN KEY (`project_id`) REFERENCES `project` (`id`)
    ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `fk_file_folder`
    FOREIGN KEY (`folder_id`) REFERENCES `folder` (`id`)
    ON DELETE CASCADE,
  CONSTRAINT `fk_file_task`
    FOREIGN KEY (`task_id`) REFERENCES `task` (`id`)
    ON DELETE SET NULL ON UPDATE CASCADE,
  CONSTRAINT `fk_file_copied_from`
    FOREIGN KEY (`copied_from_id`) REFERENCES `project_file` (`id`)
    ON DELETE SET NULL,
  CONSTRAINT `fk_file_uploaded_by`
    FOREIGN KEY (`uploaded_by`) REFERENCES `user` (`id`)
    ON DELETE SET NULL ON UPDATE CASCADE
) ENGINE=InnoDB;
