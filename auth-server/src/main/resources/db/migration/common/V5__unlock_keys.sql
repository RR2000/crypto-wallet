-- Passkeys that unlock the wallet (WebAuthn PRF). The browser asks the passkey for a secret (PRF), derives a key from
-- it and encrypts the wallet passphrase with that key: here only opaque data (base64url): the id of the credential,
-- the salt given to the passkey, the IV and the encrypted passphrase. Without the passkey nobody, this server
-- included, can read the passphrase; the keys of the wallet stay encrypted with the passphrase as before.
-- Deleted with the account, and all of them when the passphrase changes.
create table wallet_unlock_keys (
    id            varchar(36)              primary key,
    user_email    varchar(320)             not null references users (email) on delete cascade,
    label         varchar(100)             not null,
    credential_id varchar(1400)            not null,
    prf_salt      varchar(64)              not null,
    iv            varchar(32)              not null,
    ciphertext    varchar(1400)            not null,
    created_at    timestamp with time zone not null
);
create index wallet_unlock_keys_user on wallet_unlock_keys (user_email);
