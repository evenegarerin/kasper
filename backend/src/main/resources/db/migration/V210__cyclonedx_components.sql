ALTER TABLE technology RENAME TO component;
ALTER SEQUENCE technology_id_seq RENAME TO component_id_seq;
ALTER TABLE component RENAME CONSTRAINT technology_pkey TO component_pkey;
ALTER TABLE component RENAME COLUMN name TO full_name;
ALTER TABLE component ADD COLUMN type text, ADD COLUMN group_name text, ADD COLUMN name text;

UPDATE component SET
    type = CASE kind
        WHEN 'package' THEN 'library'
        WHEN 'container-image' THEN 'container'
        WHEN 'runtime' THEN 'platform'
        ELSE 'library'
    END,
    group_name = CASE
        WHEN ecosystem = 'Maven' AND strpos(full_name, ':') > 0
            THEN substr(full_name, 1, strpos(full_name, ':') - 1)
        WHEN ecosystem IN ('npm', 'Go', 'Packagist', 'SwiftURL', 'GitHub Actions') AND strpos(full_name, '/') > 0
            THEN regexp_replace(full_name, '/[^/]*$', '')
    END,
    name = CASE
        WHEN ecosystem = 'Maven' AND strpos(full_name, ':') > 0
            THEN substr(full_name, strpos(full_name, ':') + 1)
        WHEN ecosystem IN ('npm', 'Go', 'Packagist', 'SwiftURL', 'GitHub Actions') AND strpos(full_name, '/') > 0
            THEN regexp_replace(full_name, '^.*/', '')
        ELSE full_name
    END;

ALTER TABLE component ALTER COLUMN type SET NOT NULL, ALTER COLUMN name SET NOT NULL;

CREATE TEMPORARY TABLE component_merge ON COMMIT DROP AS
SELECT id AS duplicate_id, kept_id
FROM (
    SELECT id, min(id) OVER (PARTITION BY ecosystem, full_name, version) AS kept_id FROM component
) ranked
WHERE id <> kept_id;

INSERT INTO branch_technology (branch_id, technology_id, direct)
SELECT bt.branch_id, m.kept_id, bool_or(bt.direct)
FROM branch_technology bt JOIN component_merge m ON m.duplicate_id = bt.technology_id
GROUP BY bt.branch_id, m.kept_id
ON CONFLICT (branch_id, technology_id) DO UPDATE SET direct = branch_technology.direct OR EXCLUDED.direct;

INSERT INTO branch_edge (branch_id, parent_technology_id, child_technology_id)
SELECT e.branch_id, coalesce(p.kept_id, e.parent_technology_id), coalesce(c.kept_id, e.child_technology_id)
FROM branch_edge e
LEFT JOIN component_merge p ON p.duplicate_id = e.parent_technology_id
LEFT JOIN component_merge c ON c.duplicate_id = e.child_technology_id
WHERE (p.kept_id IS NOT NULL OR c.kept_id IS NOT NULL)
  AND coalesce(p.kept_id, e.parent_technology_id) <> coalesce(c.kept_id, e.child_technology_id)
ON CONFLICT DO NOTHING;

INSERT INTO technology_advisory (technology_id, advisory_id, first_seen_at)
SELECT m.kept_id, ta.advisory_id, min(ta.first_seen_at)
FROM technology_advisory ta JOIN component_merge m ON m.duplicate_id = ta.technology_id
GROUP BY m.kept_id, ta.advisory_id
ON CONFLICT DO NOTHING;

INSERT INTO technology_eol (technology_id, product, cycle, eol_date, is_eol, checked_at)
SELECT DISTINCT ON (m.kept_id) m.kept_id, e.product, e.cycle, e.eol_date, e.is_eol, e.checked_at
FROM technology_eol e JOIN component_merge m ON m.duplicate_id = e.technology_id
ORDER BY m.kept_id, e.technology_id
ON CONFLICT DO NOTHING;

DELETE FROM component c USING component_merge m WHERE c.id = m.duplicate_id;

ALTER TABLE component DROP CONSTRAINT technology_kind_ecosystem_name_version_key;
ALTER TABLE component DROP COLUMN kind;
ALTER TABLE component ADD CONSTRAINT component_ecosystem_full_name_version_key UNIQUE (ecosystem, full_name, version);

DROP INDEX technology_ecosystem_name_idx;
DROP INDEX technology_last_checked_at_idx;
DROP INDEX technology_ecosystem_lower_name_idx;
DROP INDEX technology_ecosystem_pep503_name_idx;

CREATE INDEX component_ecosystem_full_name_idx ON component (ecosystem, full_name);
CREATE INDEX component_last_checked_at_idx ON component (last_checked_at NULLS FIRST);
CREATE INDEX component_ecosystem_lower_full_name_idx ON component (ecosystem, lower(full_name));
CREATE INDEX component_ecosystem_pep503_full_name_idx ON component (ecosystem, regexp_replace(lower(full_name), '[-_.]+', '-', 'g'));

ALTER TABLE branch_technology RENAME TO branch_component;
ALTER TABLE branch_component RENAME COLUMN technology_id TO component_id;
ALTER TABLE branch_component ADD COLUMN location text;
ALTER TABLE branch_component RENAME CONSTRAINT branch_technology_pkey TO branch_component_pkey;
ALTER TABLE branch_component RENAME CONSTRAINT branch_technology_branch_id_fkey TO branch_component_branch_id_fkey;
ALTER TABLE branch_component RENAME CONSTRAINT branch_technology_technology_id_fkey TO branch_component_component_id_fkey;
ALTER INDEX branch_technology_technology_id_idx RENAME TO branch_component_component_id_idx;

ALTER TABLE branch_edge RENAME TO branch_dependency;
ALTER TABLE branch_dependency RENAME COLUMN parent_technology_id TO parent_component_id;
ALTER TABLE branch_dependency RENAME COLUMN child_technology_id TO child_component_id;
ALTER TABLE branch_dependency RENAME CONSTRAINT branch_edge_pkey TO branch_dependency_pkey;
ALTER TABLE branch_dependency RENAME CONSTRAINT branch_edge_branch_id_fkey TO branch_dependency_branch_id_fkey;
ALTER TABLE branch_dependency RENAME CONSTRAINT branch_edge_parent_technology_id_fkey TO branch_dependency_parent_component_id_fkey;
ALTER TABLE branch_dependency RENAME CONSTRAINT branch_edge_child_technology_id_fkey TO branch_dependency_child_component_id_fkey;

ALTER TABLE technology_advisory RENAME TO component_advisory;
ALTER TABLE component_advisory RENAME COLUMN technology_id TO component_id;
ALTER TABLE component_advisory RENAME CONSTRAINT technology_advisory_pkey TO component_advisory_pkey;
ALTER TABLE component_advisory RENAME CONSTRAINT technology_advisory_technology_id_fkey TO component_advisory_component_id_fkey;
ALTER TABLE component_advisory RENAME CONSTRAINT technology_advisory_advisory_id_fkey TO component_advisory_advisory_id_fkey;
ALTER INDEX technology_advisory_advisory_id_idx RENAME TO component_advisory_advisory_id_idx;

ALTER TABLE technology_eol RENAME TO component_eol;
ALTER TABLE component_eol RENAME COLUMN technology_id TO component_id;
ALTER TABLE component_eol RENAME CONSTRAINT technology_eol_pkey TO component_eol_pkey;
ALTER TABLE component_eol RENAME CONSTRAINT technology_eol_technology_id_fkey TO component_eol_component_id_fkey;

ALTER TABLE scan ADD COLUMN spec_version text;
UPDATE scan SET spec_version = 'scan-v1';
ALTER TABLE scan ALTER COLUMN spec_version SET NOT NULL;
ALTER TABLE scan DROP COLUMN schema_version;

UPDATE notification n
SET payload = jsonb_set(n.payload, '{items}', (
    SELECT coalesce(jsonb_agg(
        CASE WHEN jsonb_typeof(e.item -> 'technology') = 'object' THEN
            (e.item - 'technology') || jsonb_build_object('component', jsonb_build_object(
                'id', e.item -> 'technology' -> 'id',
                'type', CASE e.item -> 'technology' ->> 'kind'
                    WHEN 'package' THEN 'library'
                    WHEN 'container-image' THEN 'container'
                    WHEN 'runtime' THEN 'platform'
                    ELSE 'library'
                END,
                'ecosystem', e.item -> 'technology' -> 'ecosystem',
                'fullName', e.item -> 'technology' -> 'name',
                'version', e.item -> 'technology' -> 'version'
            ))
        ELSE e.item END
        ORDER BY e.ordinal
    ), '[]'::jsonb)
    FROM jsonb_array_elements(n.payload -> 'items') WITH ORDINALITY AS e(item, ordinal)
))
WHERE n.kind = 'alert' AND jsonb_typeof(n.payload -> 'items') = 'array';

DELETE FROM event_publication
WHERE event_type = 'de.progeek.kasper.ingest.ScanIngestedEvent' AND completion_date IS NULL;
