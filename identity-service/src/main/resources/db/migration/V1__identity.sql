CREATE TABLE actors (
 id uuid PRIMARY KEY, email text UNIQUE, password_hash text, phone text,
 role text NOT NULL CHECK(role IN ('customer','restaurant','rider','admin')),
 evaluation boolean NOT NULL DEFAULT false, active boolean NOT NULL DEFAULT true,
 created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE refresh_sessions (
 token_hash text PRIMARY KEY, actor_id uuid NOT NULL REFERENCES actors(id),
 expires_at timestamptz NOT NULL, revoked boolean NOT NULL DEFAULT false,
 created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX refresh_actor_idx ON refresh_sessions(actor_id);
