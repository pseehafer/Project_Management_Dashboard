-- ============================================================
-- DEV-ONLY: real passwords for the sample users, now that there
-- is a sign-in page. V2_1's comment about ?as=<id> is out of date
-- (it can't be edited: Flyway checks old files haven't changed).
--
-- Sign in with any of these, password: password123
--   alice@example.com  owner of "Capstone Demo"
--   bob@example.com    member of "Capstone Demo", owner of "Side Project"
--   cara@example.com   viewer of "Capstone Demo" (read-only)
--   dave@example.com   in no project
-- ============================================================
UPDATE `user`
SET `password_hash` = '$2a$10$40mPW1a7ZB/coXYH55ewMuxEo/3gJGbTRWU1IfqqQ/UpDsD.vY2gK'
WHERE `id` IN (1, 2, 3, 4);
