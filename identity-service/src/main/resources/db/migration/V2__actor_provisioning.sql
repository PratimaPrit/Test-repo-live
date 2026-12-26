CREATE TABLE actor_provisioning (
 actor_id uuid PRIMARY KEY REFERENCES actors(id),
 payload jsonb NOT NULL,
 created_at timestamptz NOT NULL DEFAULT now()
);
