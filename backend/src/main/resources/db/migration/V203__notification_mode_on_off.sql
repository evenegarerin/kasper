ALTER TABLE notification_setting
    DROP CONSTRAINT IF EXISTS notification_setting_mode_check;

UPDATE notification_setting SET mode = 'ON' WHERE mode <> 'OFF';

ALTER TABLE notification_setting
    ADD CONSTRAINT notification_setting_mode_check CHECK (mode IN ('ON', 'OFF'));

ALTER TABLE notification_setting
    ALTER COLUMN mode SET DEFAULT 'ON';

UPDATE notification
SET kind = 'alert', payload = jsonb_build_object('items', payload -> 'alerts')
WHERE kind = 'digest_item'
  AND sent_at IS NULL
  AND jsonb_typeof(payload -> 'alerts') = 'array'
  AND jsonb_array_length(payload -> 'alerts') > 0;

DELETE FROM notification
WHERE kind IN ('scan_report', 'digest_item')
  AND sent_at IS NULL;

DROP TABLE IF EXISTS branch_report_state;
