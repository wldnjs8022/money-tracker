-- Money model
--
-- * Every transaction belongs to a wallet (계좌): cash, bank account, credit card, investment, ...
-- * A transfer moves money between two of the user's wallets. Paying a card bill is a transfer
--   (bank → card), never an expense, so card spending is never counted twice.
-- * Balances are never stored: a wallet's balance is its opening balance plus its transactions.
--   Card balances go negative as you spend (that's debt). Net worth is the sum of all balances.
-- * Records the app filed on its own (AI drafts, a place never seen before, no category) wait in the
--   review queue (확인할 것): pending means review_reason is set and reviewed_at is null.
-- * A guest is a user row without email or password, found by the SHA-256 of the UUID its browser keeps.
--
-- Timestamps are UTC. `date` is the calendar day in Korea time.

CREATE TABLE users (
    id             CHAR(36)     NOT NULL,
    email          VARCHAR(255) NULL,
    password_hash  VARCHAR(100) NULL,
    name           VARCHAR(50)  NOT NULL DEFAULT '',
    guest          BOOLEAN      NOT NULL DEFAULT FALSE,
    guest_key_hash CHAR(64)     NULL,
    created_at     DATETIME(6)  NOT NULL,
    updated_at     DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY users_email_uq (email),
    UNIQUE KEY users_guest_key_uq (guest_key_hash),
    CONSTRAINT users_member_or_guest CHECK (
        (guest = TRUE AND email IS NULL AND password_hash IS NULL AND guest_key_hash IS NOT NULL)
        OR (guest = FALSE AND email IS NOT NULL AND password_hash IS NOT NULL AND guest_key_hash IS NULL)
    )
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE wallets (
    id              CHAR(36)    NOT NULL,
    user_id         CHAR(36)    NOT NULL,
    name            VARCHAR(40) NOT NULL,
    kind            VARCHAR(10) NOT NULL,
    opening_balance BIGINT      NOT NULL DEFAULT 0,
    color           VARCHAR(7)  NOT NULL DEFAULT '#64748b',
    sort_order      INT         NOT NULL DEFAULT 0,
    archived        BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at      DATETIME(6) NOT NULL,
    updated_at      DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    KEY wallets_user_idx (user_id),
    CONSTRAINT wallets_user_fk FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT wallets_kind_chk CHECK (kind IN ('cash', 'bank', 'card', 'invest', 'other'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE categories (
    id         CHAR(36)    NOT NULL,
    user_id    CHAR(36)    NOT NULL,
    kind       VARCHAR(10) NOT NULL,
    name       VARCHAR(30) NOT NULL,
    icon       VARCHAR(16) NOT NULL DEFAULT '📦',
    color      VARCHAR(7)  NOT NULL DEFAULT '#94a3b8',
    sort_order INT         NOT NULL DEFAULT 0,
    archived   BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    KEY categories_user_kind_idx (user_id, kind),
    CONSTRAINT categories_user_fk FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT categories_kind_chk CHECK (kind IN ('income', 'expense'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

-- Words that map quick-entry text to a category (커피 → 카페·간식). Unique per user, ignoring case.
CREATE TABLE category_keywords (
    category_id CHAR(36)    NOT NULL,
    position    INT         NOT NULL,
    keyword     VARCHAR(30) NOT NULL,
    PRIMARY KEY (category_id, position),
    CONSTRAINT category_keywords_category_fk FOREIGN KEY (category_id) REFERENCES categories (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE transactions (
    id             CHAR(36)     NOT NULL,
    user_id        CHAR(36)     NOT NULL,
    type           VARCHAR(10)  NOT NULL,
    -- Always positive, in won. The type decides the direction.
    amount         BIGINT       NOT NULL,
    date           DATE         NOT NULL,
    wallet_id      CHAR(36)     NOT NULL,
    -- Destination wallet, transfers only
    to_wallet_id   CHAR(36)     NULL,
    -- Null for transfers, or when the category was deleted (미분류)
    category_id    CHAR(36)     NULL,
    memo           VARCHAR(200) NOT NULL DEFAULT '',
    -- First word of the memo, lowercased (ReviewRules.placeKey), for the 새 곳 check
    place_key      VARCHAR(200) NOT NULL DEFAULT '',
    -- Why the record went to the review queue. Null = it never needed a look. Kept after review.
    review_reason  VARCHAR(16)  NULL,
    -- When the user confirmed it
    reviewed_at    DATETIME(6)  NULL,
    -- The original quick-entry line, if the record came from one
    source_text    VARCHAR(200) NOT NULL DEFAULT '',
    review_pending BOOLEAN AS (review_reason IS NOT NULL AND reviewed_at IS NULL) STORED,
    created_at     DATETIME(6)  NOT NULL,
    updated_at     DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    KEY transactions_user_date_idx (user_id, date),
    KEY transactions_user_place_idx (user_id, place_key),
    -- The review queue and its badge count only ever read pending rows.
    KEY transactions_user_pending_idx (user_id, review_pending, date),
    KEY transactions_wallet_idx (wallet_id),
    KEY transactions_to_wallet_idx (to_wallet_id),
    KEY transactions_category_idx (category_id),
    CONSTRAINT transactions_user_fk FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT transactions_wallet_fk FOREIGN KEY (wallet_id) REFERENCES wallets (id),
    CONSTRAINT transactions_to_wallet_fk FOREIGN KEY (to_wallet_id) REFERENCES wallets (id),
    CONSTRAINT transactions_category_fk FOREIGN KEY (category_id) REFERENCES categories (id) ON DELETE SET NULL,
    CONSTRAINT transactions_type_chk CHECK (type IN ('income', 'expense', 'transfer')),
    CONSTRAINT transactions_amount_positive CHECK (amount > 0),
    CONSTRAINT transactions_transfer_has_target CHECK ((type = 'transfer') = (to_wallet_id IS NOT NULL)),
    CONSTRAINT transactions_transfer_distinct CHECK (to_wallet_id IS NULL OR to_wallet_id <> wallet_id),
    CONSTRAINT transactions_review_reason_chk CHECK (review_reason IS NULL OR review_reason IN ('ai', 'new_place', 'uncategorized')),
    CONSTRAINT transactions_reviewed_has_reason CHECK (reviewed_at IS NULL OR review_reason IS NOT NULL)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE transaction_tags (
    transaction_id CHAR(36)    NOT NULL,
    position       INT         NOT NULL,
    tag            VARCHAR(30) NOT NULL,
    PRIMARY KEY (transaction_id, position),
    KEY transaction_tags_tag_idx (tag),
    CONSTRAINT transaction_tags_transaction_fk FOREIGN KEY (transaction_id) REFERENCES transactions (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
