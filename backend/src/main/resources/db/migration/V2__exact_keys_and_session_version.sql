-- Exact comparison for keys the app already normalizes, and a way to end sessions.
--
-- * The tables' utf8mb4_0900_ai_ci collation also folds accents, full-width forms and kana, and it
--   ignores characters such as U+200B. The app lowercases emails and place keys itself, so on these
--   two columns that extra folding only merged things that differ: 'josé@…' signed into 'jose@…',
--   and 'cafe' counted as seen after 'café' (the frontend and v2 compare place keys exactly).
-- * users.session_version is signed into every session token. Bumping it (sign-out, or a guest
--   becoming a member) ends every token issued before.

ALTER TABLE users
    MODIFY email VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NULL,
    ADD COLUMN session_version INT NOT NULL DEFAULT 0 AFTER guest_key_hash;

ALTER TABLE transactions
    MODIFY place_key VARCHAR(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL DEFAULT '';
