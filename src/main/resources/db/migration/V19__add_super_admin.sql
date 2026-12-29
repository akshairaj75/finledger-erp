-- Add platform-level Super Admin flag to users table
ALTER TABLE users
  ADD COLUMN is_super_admin TINYINT(1) NOT NULL DEFAULT 0 AFTER status;

CREATE INDEX ix_users_super_admin ON users (is_super_admin);
