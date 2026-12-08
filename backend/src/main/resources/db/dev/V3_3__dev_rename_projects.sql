-- ============================================================
-- DEV-ONLY: new names and descriptions for the two sample projects,
-- and for their root folders (the Files page shows the root folder's name).
--   1 "Capstone Demo" -> "Work Project"
--   2 "Side Project"  -> "Personal Project"
-- Older dev files still use the old names: applied files can't change.
-- ============================================================
UPDATE `project`
SET `name` = 'Work Project', `description` = 'Collaborative project with team'
WHERE `id` = 1;

UPDATE `project`
SET `name` = 'Personal Project', `description` = 'my personal project'
WHERE `id` = 2;

UPDATE `folder` SET `name` = 'Work Project'     WHERE `id` = 1 AND `root_project_id` = 1;
UPDATE `folder` SET `name` = 'Personal Project' WHERE `id` = 5 AND `root_project_id` = 2;
