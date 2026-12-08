-- ============================================================
-- DEV-ONLY: renames sample user 1 from "alice" to "kaden" (a team
-- member). V2_1 and V3_1 still say "alice": Flyway refuses to start
-- if an already-applied file changes, so the rename is done here.
--
-- Sign in as kaden@example.com, password: password123
--   owner of "Capstone Demo", member of "Side Project"
-- ============================================================
UPDATE `user`
SET `name` = 'Kaden Sheikh', `username` = 'kaden', `email` = 'kaden@example.com'
WHERE `id` = 1;

UPDATE `task`
SET `description` = 'Kaden is working on this one'
WHERE `id` = 4 AND `description` = 'Alice is working on this one';
