DROP TABLE IF EXISTS payment;
DROP TABLE IF EXISTS reservation;
DROP TABLE IF EXISTS client;
DROP TABLE IF EXISTS seat;
DROP TABLE IF EXISTS offer;
DROP TABLE IF EXISTS vendor;

CREATE TABLE vendor
(
    id   INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL
);

CREATE UNIQUE INDEX vendor_name_unique ON vendor (name);

CREATE TABLE offer
(
    id          TEXT PRIMARY KEY,
    name        TEXT    NOT NULL,
    vendor_id   INTEGER NOT NULL REFERENCES vendor (id),
    currency    TEXT    NOT NULL,
    amount      TEXT    NOT NULL,
    description TEXT    NOT NULL,
    quantity    INTEGER NOT NULL CHECK (quantity >= 0),
    version     INTEGER NOT NULL CHECK (version >= 0),
    participant_mode TEXT NOT NULL DEFAULT 'NONE' CHECK (participant_mode IN ('NONE', 'NAMED', 'GROUP')),
    seat_mode        TEXT NOT NULL DEFAULT 'NONE' CHECK (seat_mode IN ('NONE', 'REQUIRED')),
    parent_offer_id  TEXT REFERENCES offer (id),
    discount_percent TEXT
);

CREATE TABLE seat
(
    offer_id        TEXT NOT NULL REFERENCES offer (id) ON DELETE CASCADE,
    parent_offer_id TEXT NOT NULL,
    label           TEXT NOT NULL,
    line_id         TEXT,
    PRIMARY KEY (offer_id, label),
    UNIQUE (parent_offer_id, label)
);

CREATE INDEX seat_line_id_idx ON seat (line_id);

CREATE TABLE client
(
    id    TEXT PRIMARY KEY,
    name  TEXT NOT NULL,
    email TEXT NOT NULL
);

CREATE TABLE reservation
(
    id                      TEXT PRIMARY KEY,
    version                 INTEGER NOT NULL CHECK (version >= 0 ),
    client_id               TEXT    NOT NULL REFERENCES client (id),
    offer_items_data        TEXT    NOT NULL, -- JSON dump
    status                  TEXT    NOT NULL CHECK (status IN ('RESERVED', 'PAID', 'CANCELED')),
    create_timestamp        INTEGER NOT NULL,
    last_modified_timestamp INTEGER NOT NULL
);

CREATE TABLE payment
(
    id                      TEXT    PRIMARY KEY,
    reservation_id          TEXT    NOT NULL REFERENCES reservation (id),
    amount                  TEXT    NOT NULL,
    currency                TEXT    NOT NULL,
    payment_method          TEXT    NOT NULL CHECK (payment_method IN ('CARD', 'CASH', 'BLIK')),
    payment_method_details  TEXT    NOT NULL, -- JSON dump of the details object for payment_method
    payment_timestamp       INTEGER NOT NULL
);

CREATE INDEX reservation_client_id_idx ON reservation (client_id);

CREATE INDEX payment_reservation_id_idx ON payment (reservation_id);
