package requirements

import (
	"testing"

	"github.com/progeek/kasper/scanner/internal/testutil"
)

func TestGolden(t *testing.T) {
	testutil.GoldenParse(t, Parser, "basic", "requirements-dev.txt")
}

func TestMatch(t *testing.T) {
	for p, want := range map[string]bool{
		"requirements.txt":          true,
		"svc/requirements-prod.txt": true,
		"requirements.in":           false,
		"dev-requirements.txt":      false,
	} {
		if got := Parser.Match(p); got != want {
			t.Errorf("Match(%q) = %v, want %v", p, got, want)
		}
	}
}
