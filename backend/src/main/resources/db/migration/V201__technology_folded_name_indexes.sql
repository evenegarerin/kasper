CREATE INDEX technology_ecosystem_lower_name_idx ON technology (ecosystem, lower(name));

CREATE INDEX technology_ecosystem_pep503_name_idx ON technology (ecosystem, regexp_replace(lower(name), '[-_.]+', '-', 'g'));
