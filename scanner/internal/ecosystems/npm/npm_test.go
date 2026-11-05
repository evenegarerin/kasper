package npm

import (
	"testing"

	"github.com/progeek/kasper/scanner/internal/ecosystems"
	"github.com/progeek/kasper/scanner/internal/testutil"
)

func TestGolden(t *testing.T) {
	testutil.GoldenParse(t, Parser, "v3", "package-lock.json")
	testutil.GoldenParse(t, Parser, "v2-workspaces", "package-lock.json")
}

func TestMatch(t *testing.T) {
	for p, want := range map[string]bool{
		"package-lock.json":         true,
		"web/package-lock.json":     true,
		"package.json":              false,
		"npm-shrinkwrap.json":       false,
		"web/package-lock.json.bak": false,
	} {
		if got := Parser.Match(p); got != want {
			t.Errorf("Match(%q) = %v, want %v", p, got, want)
		}
	}
}

func TestLockfileV1Rejected(t *testing.T) {
	_, err := Parser.Parse(ecosystems.Input{Path: "package-lock.json", Data: []byte(`{"lockfileVersion":1,"dependencies":{}}`)})
	if err == nil {
		t.Fatal("expected error for lockfileVersion 1")
	}
}
