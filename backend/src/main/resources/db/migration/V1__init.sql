-- SyntaxGuard initial schema

CREATE TABLE users (
    id                  UUID PRIMARY KEY,
    github_id           BIGINT       NOT NULL UNIQUE,
    login               VARCHAR(100) NOT NULL,
    name                VARCHAR(255),
    email               VARCHAR(255),
    avatar_url          VARCHAR(500),
    github_access_token VARCHAR(255),
    role                VARCHAR(20)  NOT NULL,
    created_at          TIMESTAMPTZ  NOT NULL
);

CREATE TABLE repository_connections (
    id              UUID PRIMARY KEY,
    user_id         UUID         NOT NULL REFERENCES users (id),
    github_repo_id  BIGINT       NOT NULL UNIQUE,
    owner           VARCHAR(100) NOT NULL,
    name            VARCHAR(150) NOT NULL,
    full_name       VARCHAR(255) NOT NULL,
    html_url        VARCHAR(500),
    description     VARCHAR(1000),
    default_branch  VARCHAR(100),
    webhook_enabled BOOLEAN      NOT NULL DEFAULT FALSE,
    webhook_id      BIGINT,
    active          BOOLEAN      NOT NULL DEFAULT TRUE,
    connected_at    TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_repositories_user ON repository_connections (user_id);

CREATE TABLE pull_request_reviews (
    id             UUID PRIMARY KEY,
    repository_id  UUID         NOT NULL REFERENCES repository_connections (id),
    pr_number      INTEGER      NOT NULL,
    pr_title       VARCHAR(500),
    pr_author      VARCHAR(100),
    head_sha       VARCHAR(64),
    base_branch    VARCHAR(150),
    head_branch    VARCHAR(150),
    html_url       VARCHAR(500),
    status         VARCHAR(20)  NOT NULL,
    score          INTEGER,
    summary        VARCHAR(4000),
    files_changed  INTEGER      NOT NULL DEFAULT 0,
    trigger_source VARCHAR(20)  NOT NULL,
    triggered_by   UUID REFERENCES users (id),
    created_at     TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_reviews_repository ON pull_request_reviews (repository_id);
CREATE INDEX idx_reviews_created_at ON pull_request_reviews (created_at);
CREATE INDEX idx_reviews_head_sha ON pull_request_reviews (repository_id, pr_number, head_sha);

CREATE TABLE review_findings (
    id          UUID PRIMARY KEY,
    review_id   UUID          NOT NULL REFERENCES pull_request_reviews (id) ON DELETE CASCADE,
    rule_id     VARCHAR(60)   NOT NULL,
    category    VARCHAR(30)   NOT NULL,
    severity    VARCHAR(20)   NOT NULL,
    source      VARCHAR(10)   NOT NULL,
    file_path   VARCHAR(500),
    line_number INTEGER,
    title       VARCHAR(200)  NOT NULL,
    description VARCHAR(4000) NOT NULL,
    suggestion  VARCHAR(1000)
);

CREATE INDEX idx_findings_review ON review_findings (review_id);
