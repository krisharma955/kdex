CREATE TABLE clerk_identities (
    issuer VARCHAR(255) NOT NULL,
    subject VARCHAR(128) NOT NULL,
    user_id UUID NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
    PRIMARY KEY (issuer, subject)
);
