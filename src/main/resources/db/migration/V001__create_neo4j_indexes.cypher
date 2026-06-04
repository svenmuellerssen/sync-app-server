// Composite Index on (accountName, syncId) for fast event lookup
CREATE INDEX idx_event_account_syncId IF NOT EXISTS
FOR (e:ContactEventNode) ON (e.accountName, e.syncId);

// Index on accountName for fast contact metadata retrieval
CREATE INDEX idx_contact_accountName IF NOT EXISTS
FOR (c:ContactEventStreamNode) ON (c.accountName);

// Index on syncId for fast lookups by sync identifier
CREATE INDEX idx_event_syncId IF NOT EXISTS
FOR (e:ContactEventNode) ON (e.syncId);

// Index on eventType for efficient event filtering
CREATE INDEX idx_event_type IF NOT EXISTS
FOR (e:ContactEventNode) ON (e.eventType);
