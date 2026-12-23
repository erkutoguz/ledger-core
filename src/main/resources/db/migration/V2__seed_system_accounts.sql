-- external clearing try and usd accounts
INSERT INTO accounts (
    account_type,
    currency,
    balance,
    allow_negative
) VALUES (
    'EXTERNAL_CLEARING',
    'TRY',
    0,
    TRUE
);

INSERT INTO accounts (
    account_type,
    currency,
    balance,
    allow_negative
) VALUES (
    'EXTERNAL_CLEARING',
    'USD',
    0,
    TRUE
);

-- fee revenue try and usd accounts
INSERT INTO accounts (
    account_type,
    currency,
    balance,
    allow_negative
) VALUES (
    'FEE_REVENUE',
    'TRY',
    0,
    FALSE
);

INSERT INTO accounts (
    account_type,
    currency,
    balance,
    allow_negative
) VALUES (
    'FEE_REVENUE',
    'USD',
    0,
    FALSE
);