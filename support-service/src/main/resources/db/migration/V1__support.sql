CREATE TABLE tickets(id uuid PRIMARY KEY, order_id uuid NOT NULL, customer_id uuid NOT NULL, evaluation boolean NOT NULL, message text NOT NULL, status text NOT NULL DEFAULT 'OPEN', resolution text, created_at timestamptz NOT NULL DEFAULT now(), updated_at timestamptz NOT NULL DEFAULT now());
CREATE INDEX tickets_customer ON tickets(customer_id,created_at);
CREATE TABLE ticket_audit(id uuid PRIMARY KEY, ticket_id uuid NOT NULL REFERENCES tickets(id), actor_id uuid NOT NULL, status text NOT NULL, note text, created_at timestamptz NOT NULL DEFAULT now());
CREATE TABLE tool_audit(id uuid PRIMARY KEY, actor_id uuid NOT NULL, order_id uuid NOT NULL, tool_name text NOT NULL, order_version bigint, outcome text NOT NULL, created_at timestamptz NOT NULL DEFAULT now());
