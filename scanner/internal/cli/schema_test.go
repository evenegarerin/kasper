package cli

import (
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
	"reflect"
	"strings"
	"testing"
)

// schemaPath is the shared contract at the repository root.
var schemaPath = filepath.Join("..", "..", "..", "schema", "scan-v1.json")

// validateAgainstSchema checks a payload against schema/scan-v1.json (if the
// file exists) with a minimal JSON Schema subset validator, plus the
// constraints the schema cannot express (unique ids, dependsOn references).
func validateAgainstSchema(t *testing.T, payload []byte) {
	t.Helper()
	var doc any
	if err := json.Unmarshal(payload, &doc); err != nil {
		t.Fatalf("payload is not JSON: %v", err)
	}
	checkGraph(t, doc)

	raw, err := os.ReadFile(schemaPath)
	if os.IsNotExist(err) {
		t.Logf("%s not found; skipping JSON Schema validation", schemaPath)
		return
	}
	if err != nil {
		t.Fatal(err)
	}
	var schema map[string]any
	if err := json.Unmarshal(raw, &schema); err != nil {
		t.Fatalf("schema: %v", err)
	}
	v := validator{root: schema}
	for _, e := range v.validate(schema, doc, "$") {
		t.Errorf("schema violation: %s", e)
	}
}

func checkGraph(t *testing.T, doc any) {
	t.Helper()
	techs, _ := doc.(map[string]any)["technologies"].([]any)
	ids := map[string]bool{}
	for _, tech := range techs {
		id, _ := tech.(map[string]any)["id"].(string)
		if ids[id] {
			t.Errorf("duplicate technology id %q", id)
		}
		ids[id] = true
	}
	for _, tech := range techs {
		deps, _ := tech.(map[string]any)["dependsOn"].([]any)
		for _, d := range deps {
			if !ids[d.(string)] {
				t.Errorf("dependsOn references unknown id %v", d)
			}
		}
	}
}

type validator struct{ root map[string]any }

func (v validator) validate(s map[string]any, x any, at string) []string {
	if ref, ok := s["$ref"].(string); ok {
		return v.validate(v.resolve(ref), x, at)
	}
	var errs []string
	fail := func(format string, args ...any) { errs = append(errs, at+": "+fmt.Sprintf(format, args...)) }

	if c, ok := s["const"]; ok && !reflect.DeepEqual(c, x) {
		fail("want const %v, got %v", c, x)
	}
	if enum, ok := s["enum"].([]any); ok {
		found := false
		for _, e := range enum {
			found = found || reflect.DeepEqual(e, x)
		}
		if !found {
			fail("%v not in enum %v", x, enum)
		}
	}
	if typ, ok := s["type"].(string); ok && !hasType(x, typ) {
		fail("want type %s, got %T", typ, x)
		return errs
	}
	switch val := x.(type) {
	case string:
		if n, ok := s["minLength"].(float64); ok && len(val) < int(n) {
			fail("shorter than %v", n)
		}
		if s["format"] == "email" && !strings.Contains(val, "@") {
			fail("not an email: %q", val)
		}
	case map[string]any:
		if req, ok := s["required"].([]any); ok {
			for _, r := range req {
				if _, ok := val[r.(string)]; !ok {
					fail("missing required property %q", r)
				}
			}
		}
		props, _ := s["properties"].(map[string]any)
		for k, pv := range val {
			if ps, ok := props[k].(map[string]any); ok {
				errs = append(errs, v.validate(ps, pv, at+"."+k)...)
			} else if ap, ok := s["additionalProperties"].(bool); ok && !ap {
				fail("additional property %q not allowed", k)
			}
		}
	case []any:
		if items, ok := s["items"].(map[string]any); ok {
			for i, it := range val {
				errs = append(errs, v.validate(items, it, fmt.Sprintf("%s[%d]", at, i))...)
			}
		}
		if s["uniqueItems"] == true {
			for i := range val {
				for j := i + 1; j < len(val); j++ {
					if reflect.DeepEqual(val[i], val[j]) {
						fail("items %d and %d are equal", i, j)
					}
				}
			}
		}
	}
	return errs
}

func (v validator) resolve(ref string) map[string]any {
	var cur any = v.root
	for _, part := range strings.Split(strings.TrimPrefix(ref, "#/"), "/") {
		cur = cur.(map[string]any)[part]
	}
	return cur.(map[string]any)
}

func hasType(x any, typ string) bool {
	switch typ {
	case "object":
		_, ok := x.(map[string]any)
		return ok
	case "array":
		_, ok := x.([]any)
		return ok
	case "string":
		_, ok := x.(string)
		return ok
	case "boolean":
		_, ok := x.(bool)
		return ok
	case "integer":
		f, ok := x.(float64)
		return ok && f == float64(int64(f))
	case "number":
		_, ok := x.(float64)
		return ok
	case "null":
		return x == nil
	}
	return true
}

func TestSchemaValidatorRejectsBadPayload(t *testing.T) {
	if _, err := os.Stat(schemaPath); err != nil {
		t.Skip("schema not present")
	}
	raw, _ := os.ReadFile(schemaPath)
	var schema map[string]any
	_ = json.Unmarshal(raw, &schema)
	var doc any
	_ = json.Unmarshal([]byte(`{"schemaVersion":2,"scanner":{},"author":{"email":"x"},"repository":{},"technologies":[{"id":"n1","kind":"package","ecosystem":"npm"}]}`), &doc)
	if errs := (validator{root: schema}).validate(schema, doc, "$"); len(errs) < 4 {
		t.Fatalf("validator too lenient, got %v", errs)
	}
}
