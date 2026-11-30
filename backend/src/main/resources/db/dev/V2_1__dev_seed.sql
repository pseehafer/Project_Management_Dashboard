-- ============================================================
-- DEV-ONLY sample data (loaded by the `dev` profile only, see
-- application-dev.properties). Lets you try the filesystem before
-- the login / project / task APIs exist.
--
-- Open a page with ?as=<id> to act as a user, e.g.
--   http://localhost:8080/files.html?as=2
--     1 alice  owner of "Capstone Demo"
--     2 bob    member of "Capstone Demo", owner of "Side Project"
--     3 cara   viewer of "Capstone Demo" (read-only)
--     4 dave   in no project (sees nothing)
-- Password hashes are placeholders: there is no login yet.
--
-- Numbered 2.1 so that later real migrations (V3, V4, ...) still
-- run after it on a dev database.
-- ============================================================

INSERT INTO `user` (`id`, `name`, `username`, `email`, `password_hash`, `bio`) VALUES
  (1, 'Alice Owner',   'alice', 'alice@example.com', 'dev-placeholder-not-a-real-hash', 'Owns the demo project'),
  (2, 'Bob Member',    'bob',   'bob@example.com',   'dev-placeholder-not-a-real-hash', 'Working on the database'),
  (3, 'Cara Viewer',   'cara',  'cara@example.com',  'dev-placeholder-not-a-real-hash', 'Can look but not touch'),
  (4, 'Dave Outsider', 'dave',  'dave@example.com',  'dev-placeholder-not-a-real-hash', 'Not in any project');

INSERT INTO `project` (`id`, `name`, `description`, `visibility`, `owner_id`) VALUES
  (1, 'Capstone Demo', 'Sample project for trying the file system', 'private', 1),
  (2, 'Side Project',  'A second project, so the Files page shows more than one top-level folder', 'private', 2);

INSERT INTO `project_member` (`project_id`, `user_id`, `role`) VALUES
  (1, 1, 'owner'), (1, 2, 'member'), (1, 3, 'viewer'),
  (2, 2, 'owner'), (2, 1, 'member');

INSERT INTO `task` (`id`, `project_id`, `name`, `description`, `status`, `position`, `assignee_id`, `created_by`) VALUES
  (1, 1, 'Write requirements',  'Finish the functional requirements list', 'todo', 0, NULL, 1),
  (2, 1, 'Collect UI feedback', 'Ask classmates about the mockups', 'todo', 1, NULL, 1),
  (3, 1, 'Design database',     'Bob is working on this: files attached to it are read-only for everyone else', 'in_progress', 0, 2, 1),
  (4, 1, 'Build file browser',  'Alice is working on this one', 'in_progress', 1, 1, 1),
  (5, 1, 'Kanban mockups',      'Waiting for the team to review', 'review', 0, 1, 2),
  (6, 1, 'Set up GitHub repo',  'Branches, PR reviews, issue board', 'done', 0, 2, 1),
  (7, 2, 'Pick a project idea', NULL, 'todo', 0, NULL, 2);

-- Root folder of each project (root_project_id set) plus a few subfolders.
-- Files aren't seeded because their bytes must exist on disk: upload some in the browser.
INSERT INTO `folder` (`id`, `project_id`, `parent_id`, `root_project_id`, `name`, `created_by`) VALUES
  (1, 1, NULL, 1,    'Capstone Demo', 1),
  (2, 1, 1,    NULL, 'Docs',          1),
  (3, 1, 2,    NULL, 'Meeting notes', 1),
  (4, 1, 1,    NULL, 'Design',        2),
  (5, 2, NULL, 2,    'Side Project',  2);
