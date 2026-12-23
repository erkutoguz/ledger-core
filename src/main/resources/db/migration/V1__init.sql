-- users
CREATE TABLE users (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email           VARCHAR(255)    NOT NULL,
    password_hash   VARCHAR(255)    NOT NULL,
    role            VARCHAR(20)     NOT NULL DEFAULT 'USER',
    status          VARCHAR(20)     NOT NULL DEFAULT 'ACTIVE',
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ     NOT NULL DEFAULT NOW(),

    CONSTRAINT chk_user_role
                   CHECK (role IN ('USER', 'ADMIN')),

    CONSTRAINT chk_user_status
                   CHECK (status IN ('ACTIVE', 'DISABLED'))
);

CREATE UNIQUE INDEX uq_users_email
    ON users (LOWER(email));

-- refresh tokens
CREATE TABLE refresh_tokens (
    id          UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    token_hash  CHAR(64)    NOT NULL,
    expires_at  TIMESTAMPTZ NOT NULL,
    revoked_at  TIMESTAMPTZ,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT chk_refresh_token_expiry
                    CHECK (created_at < expires_at),

    CONSTRAINT uq_refresh_token_hash
                    UNIQUE (token_hash)
);

CREATE INDEX idx_refresh_tokens_user_id
    ON refresh_tokens (user_id);

CREATE INDEX idx_refresh_tokens_expires_at
    ON refresh_tokens (expires_at);

-- accounts
CREATE TABLE accounts (
    id              UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id         UUID        REFERENCES users (id),
    account_type    VARCHAR(32) NOT NULL,
    currency        VARCHAR(3)     NOT NULL,
    balance         BIGINT      NOT NULL DEFAULT 0,
    allow_negative  BOOLEAN     NOT NULL DEFAULT FALSE,
    status          VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT chk_account_type
                      CHECK (account_type IN ('USER_WALLET', 'EXTERNAL_CLEARING', 'FEE_REVENUE')),

    CONSTRAINT chk_account_status
                      CHECK (status IN ('ACTIVE', 'FROZEN', 'CLOSED')),

    CONSTRAINT chk_account_currency
                      CHECK (currency ~ ('^[A-Z]{3}$')),

    CONSTRAINT chk_account_owner_rule
                      CHECK (
                          (account_type = 'USER_WALLET' AND user_id IS NOT NULL)
                          OR
                          (account_type <> 'USER_WALLET' AND user_id IS NULL)
                      ),

    CONSTRAINT chk_account_negative_policy
                      CHECK (NOT allow_negative OR account_type = 'EXTERNAL_CLEARING'),

    CONSTRAINT chk_account_balance
                      CHECK (allow_negative OR balance >= 0),

    CONSTRAINT chk_account_closed_balance
                      CHECK (status <> 'CLOSED' OR balance = 0)
);

CREATE UNIQUE INDEX uq_accounts_user_currency
    ON accounts (user_id, currency)
    WHERE account_type = 'USER_WALLET';

CREATE UNIQUE INDEX uq_accounts_system_currency
    ON accounts (account_type, currency)
    WHERE account_type <> 'USER_WALLET';

-- journal entries
CREATE TABLE journal_entries (
    id              UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    entry_type      VARCHAR(20) NOT NULL,
    reference_id    UUID        REFERENCES journal_entries (id),
    currency        VARCHAR(3)     NOT NULL,
    description     VARCHAR(128),
    initiated_by    UUID        REFERENCES users (id),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT chk_journal_entry_type
                             CHECK (entry_type IN ('DEPOSIT', 'WITHDRAW', 'TRANSFER', 'REVERSAL')),

    CONSTRAINT chk_journal_reference_id
                             CHECK (
                                 (entry_type = 'REVERSAL' AND reference_id IS NOT NULL AND reference_id <> id)
                                 OR
                                 (entry_type <> 'REVERSAL' AND reference_id IS NULL)
                             ),

    CONSTRAINT chk_journal_currency
                             CHECK (currency ~ ('^[A-Z]{3}$'))
);

CREATE UNIQUE INDEX uq_journal_entries_reversal_ref
    ON journal_entries (reference_id)
    WHERE reference_id IS NOT NULL;

-- postings
CREATE TABLE postings (
    id                  UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    journal_entry_id    UUID        NOT NULL REFERENCES journal_entries (id),
    account_id          UUID        NOT NULL REFERENCES accounts (id),
    direction           VARCHAR(20) NOT NULL,
    amount              BIGINT      NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT  NOW(),

    CONSTRAINT chk_posting_direction
                      CHECK (direction IN ('DEBIT', 'CREDIT')),

    CONSTRAINT chk_posting_amount
                      CHECK (amount > 0)
);

CREATE INDEX idx_postings_account_created_id
    ON postings (account_id, created_at DESC, id DESC);

CREATE INDEX idx_postings_journal_entry_id
    ON postings (journal_entry_id);

-- idempotency_keys
CREATE TABLE idempotency_keys (
    id                  UUID            PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id             UUID            NOT NULL REFERENCES users (id),
    idempotency_key     VARCHAR(128)    NOT NULL,
    request_hash        VARCHAR(64)        NOT NULL,
    status              VARCHAR(20)     NOT NULL DEFAULT 'IN_PROGRESS',
    response_status     INTEGER,
    response_body       JSONB,
    journal_entry_id    UUID            REFERENCES journal_entries (id),
    expires_at          TIMESTAMPTZ     NOT NULL,
    created_at          TIMESTAMPTZ     NOT NULL DEFAULT NOW(),

    CONSTRAINT chk_idempotency_key_status
                    CHECK (status IN ('IN_PROGRESS', 'COMPLETED')),

    CONSTRAINT uq_idempotency_key_user_key
                    UNIQUE (user_id, idempotency_key),

    CONSTRAINT chk_idempotency_key_completion_state
                    CHECK (
                        (status = 'IN_PROGRESS' AND response_status IS NULL AND response_body IS NULL)
                        OR
                        (status = 'COMPLETED' AND response_status IS NOT NULL AND response_body IS NOT NULL)
                    )
);

CREATE INDEX idx_idempotency_keys_expires_at
    ON idempotency_keys (expires_at);

-- journal entries and postings cannot be deleted or updated
CREATE OR REPLACE FUNCTION prevent_ledger_mutation()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION '% is append-only; % is not allowed', TG_TABLE_NAME, TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_journal_entries_immutable
    BEFORE UPDATE OR DELETE ON journal_entries
    FOR EACH ROW EXECUTE FUNCTION prevent_ledger_mutation();

CREATE TRIGGER trg_postings_immutable
    BEFORE UPDATE OR DELETE ON postings
    FOR EACH ROW EXECUTE FUNCTION prevent_ledger_mutation();