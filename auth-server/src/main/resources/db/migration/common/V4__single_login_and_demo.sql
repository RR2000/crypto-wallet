-- Single login (Zitadel) and the one-click demo. Only new columns with defaults: no existing row is rewritten (the
-- wallet column and the password hash, which now works as the wallet passphrase, stay as they are), and an older
-- image still starts on this schema (Flyway ignores migrations from the future).
-- idp_subject: the Zitadel "sub" linked to the account (several NULLs are allowed by a unique index).
alter table users add column idp_subject varchar(255);
create unique index users_idp_subject on users (idp_subject);
-- password_login: false = no email + password sign-in for this account (linked to Zitadel by email, born from Zitadel,
-- or a demo sandbox); the hash in "password" still checks the wallet passphrase.
alter table users add column password_login boolean not null default true;
-- demo_expires_at: set only on demo sandboxes, deleted after this moment with their wallet.
alter table users add column demo_expires_at timestamp with time zone;
