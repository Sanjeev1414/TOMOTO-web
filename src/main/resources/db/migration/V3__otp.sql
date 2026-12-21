-- Step 13: phone + OTP login.
-- The code itself is never stored: only HMAC-SHA256(server secret, phone:code).
CREATE TABLE otp_codes (
    id         bigserial PRIMARY KEY,
    phone      text        NOT NULL,
    code_hash  text        NOT NULL,
    attempts   int         NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    expires_at timestamptz NOT NULL,
    created_at timestamptz NOT NULL
);
CREATE INDEX otp_codes_phone_created ON otp_codes (phone, created_at DESC);
