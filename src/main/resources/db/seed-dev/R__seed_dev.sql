-- local dev only. all seeded users use password DevPass123!
INSERT INTO users (
    id,
    email,
    password_hash,
    role,
    status
) VALUES
      ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'alice@test.local', '$2a$10$gG14nPtnmIkZ8CA0I/XEgeUqekxNJsQ8IF6dnXsE9NLEb59LVuWLO', 'USER',  'ACTIVE'),
      ('bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb', 'bob@test.local',   '$2a$10$Ekcdkj9KlSI0dTMEZfoLAuyFxeUG26yLNGsrlGJ8E8J6XorZaxDtm',   'USER',  'ACTIVE'),
      ('99999999-9999-9999-9999-999999999999', 'admin@test.local', '$2a$10$f064Fw/bzRORv2xQUoXRyuy/afoIhFZo1VzrW/vV6ci9lb9faL/UO', 'ADMIN', 'ACTIVE')
    ON CONFLICT (id) DO NOTHING;

INSERT INTO accounts (
    id,
    user_id,
    account_type,
    currency,
    balance,
    allow_negative,
    status
) VALUES
      ('00000000-0000-0000-0000-000000000001', NULL, 'EXTERNAL_CLEARING', 'TRY', 0, TRUE,  'ACTIVE'),
      ('00000000-0000-0000-0000-000000000002', NULL, 'EXTERNAL_CLEARING', 'USD', 0, TRUE,  'ACTIVE'),
      ('00000000-0000-0000-0000-000000000003', NULL, 'FEE_REVENUE',       'TRY', 0, FALSE, 'ACTIVE'),
      ('00000000-0000-0000-0000-000000000004', NULL, 'FEE_REVENUE',       'USD', 0, FALSE, 'ACTIVE')
    ON CONFLICT (id) DO NOTHING;

INSERT INTO accounts (
    id,
    user_id,
    account_type,
    currency,
    balance,
    allow_negative,
    status
) VALUES
      ('11111111-1111-1111-1111-111111111111', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'USER_WALLET', 'TRY', 0, FALSE, 'ACTIVE'),
      ('22222222-2222-2222-2222-222222222222', 'bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb', 'USER_WALLET', 'TRY', 0, FALSE, 'ACTIVE'),
      ('33333333-3333-3333-3333-333333333333', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'USER_WALLET', 'USD', 0, FALSE, 'ACTIVE')
    ON CONFLICT (id) DO NOTHING;
