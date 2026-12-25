CREATE TABLE app_user (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    login text NOT NULL UNIQUE,
    password_hash text NOT NULL,
    role text NOT NULL CHECK (role IN ('ADMIN','OPERATOR')),
    active boolean NOT NULL DEFAULT true
);

CREATE TABLE product (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sku text NOT NULL UNIQUE,
    name text NOT NULL,
    min_qty integer NOT NULL DEFAULT 0 CHECK (min_qty >= 0)
);

CREATE TABLE location (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code text NOT NULL UNIQUE,
    name text NOT NULL
);

CREATE TABLE balance (
    product_id bigint NOT NULL REFERENCES product,
    location_id bigint NOT NULL REFERENCES location,
    qty integer NOT NULL CHECK (qty >= 0),
    PRIMARY KEY (product_id, location_id)
);

CREATE TABLE operation (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    actor_id bigint NOT NULL REFERENCES app_user,
    request_id uuid NOT NULL,
    product_id bigint NOT NULL REFERENCES product,
    from_id bigint REFERENCES location,
    to_id bigint NOT NULL REFERENCES location,
    qty integer NOT NULL CHECK (qty > 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (actor_id, request_id),
    CHECK (from_id IS NULL OR from_id <> to_id)
);

CREATE UNIQUE INDEX one_opening ON operation(product_id, to_id) WHERE from_id IS NULL;
CREATE INDEX journal_order ON operation(created_at DESC, id DESC);
