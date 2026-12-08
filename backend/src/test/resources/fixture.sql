-- Test data, reloaded before every API test (see ApiTestSupport).
--
-- Users:    1 kaden, 2 bob, 3 cara, 4 dave (not in any project)
-- Projects: 1 Alpha (kaden owner, bob member, cara viewer)
--           2 Beta  (bob owner)
--           3 Gamma (kaden owner, no folders yet: root is created on first use)
-- Tasks:    10 "Design database"  Alpha, in_progress, bob   <- its files are read-only for others
--           11 "Write report"     Alpha, todo
--           12 "Login page"       Alpha, in_progress, kaden
--           13 "Mockups"          Alpha, review, kaden
--           20 "Beta task"        Beta,  todo
-- Folders:  100 Alpha (root) / 101 Docs / 102 Specs        200 Beta (root)

SET REFERENTIAL_INTEGRITY FALSE;
TRUNCATE TABLE activity_log RESTART IDENTITY;
TRUNCATE TABLE project_file RESTART IDENTITY;
TRUNCATE TABLE folder RESTART IDENTITY;
TRUNCATE TABLE task_dependency;
TRUNCATE TABLE task_review RESTART IDENTITY;
TRUNCATE TABLE comment RESTART IDENTITY;
TRUNCATE TABLE task RESTART IDENTITY;
TRUNCATE TABLE project_member;
TRUNCATE TABLE project RESTART IDENTITY;
TRUNCATE TABLE user_avatar;
TRUNCATE TABLE user RESTART IDENTITY;
TRUNCATE TABLE company RESTART IDENTITY;
SET REFERENTIAL_INTEGRITY TRUE;

INSERT INTO user (id, name, username, email, password_hash) VALUES
    (1, 'Kaden Sheikh',  'kaden', 'kaden@test.local', 'not-a-real-hash'),
    (2, 'Bob Member',    'bob',   'bob@test.local',   'not-a-real-hash'),
    (3, 'Cara Viewer',   'cara',  'cara@test.local',  'not-a-real-hash'),
    (4, 'Dave Outsider', 'dave',  'dave@test.local',  'not-a-real-hash');

INSERT INTO project (id, name, description, owner_id) VALUES
    (1, 'Alpha', 'Main test project', 1),
    (2, 'Beta',  'Bob''s project',    2),
    (3, 'Gamma', 'No folders yet',    1);

INSERT INTO project_member (project_id, user_id, role) VALUES
    (1, 1, 'owner'), (1, 2, 'member'), (1, 3, 'viewer'),
    (2, 2, 'owner'),
    (3, 1, 'owner');

INSERT INTO task (id, project_id, name, status, position, assignee_id, created_by) VALUES
    (10, 1, 'Design database', 'in_progress', 0, 2,    1),
    (11, 1, 'Write report',    'todo',        0, NULL, 1),
    (12, 1, 'Login page',      'in_progress', 1, 1,    1),
    (13, 1, 'Mockups',         'review',      0, 1,    1),
    (20, 2, 'Beta task',       'todo',        0, NULL, 2);

INSERT INTO folder (id, project_id, parent_id, root_project_id, name, created_by) VALUES
    (100, 1, NULL, 1,    'Alpha', 1),
    (101, 1, 100,  NULL, 'Docs',  1),
    (102, 1, 101,  NULL, 'Specs', 1),
    (200, 2, NULL, 2,    'Beta',  2);

-- New rows get ids from 1000 so they never collide with the fixed ids above.
ALTER TABLE user    ALTER COLUMN id RESTART WITH 1000;
ALTER TABLE project ALTER COLUMN id RESTART WITH 1000;
ALTER TABLE task    ALTER COLUMN id RESTART WITH 1000;
ALTER TABLE folder  ALTER COLUMN id RESTART WITH 1000;
