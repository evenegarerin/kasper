package docker

import (
	"testing"

	"github.com/progeek/kasper/scanner/internal/testutil"
)

func TestGolden(t *testing.T) {
	testutil.GoldenParse(t, Parser, "multistage", "Dockerfile")
}

func TestMatch(t *testing.T) {
	for p, want := range map[string]bool{
		"Dockerfile":            true,
		"svc/Dockerfile":        true,
		"svc/api.Dockerfile":    true,
		"Dockerfile.dev":        true,
		"Dockerfile-old":        false,
		"docker-compose.yml":    false,
		"dockerfiles/README.md": false,
	} {
		if got := Parser.Match(p); got != want {
			t.Errorf("Match(%q) = %v, want %v", p, got, want)
		}
	}
}

func TestSplitRef(t *testing.T) {
	cases := []struct{ ref, name, version string }{
		{"node", "node", "latest"},
		{"node:18-alpine", "node", "18-alpine"},
		{"ghcr.io/acme/app:1.2", "ghcr.io/acme/app", "1.2"},
		{"localhost:5000/app", "localhost:5000/app", "latest"},
		{"alpine@sha256:abc", "alpine", "sha256:abc"},
		{"alpine:3.19@sha256:abc", "alpine", "3.19"},
		{"docker.io/library/redis:7", "redis", "7"},
		{"docker.io/bitnami/redis:7", "bitnami/redis", "7"},
	}
	for _, c := range cases {
		n, v := splitRef(c.ref)
		if n != c.name || v != c.version {
			t.Errorf("splitRef(%q) = %q, %q; want %q, %q", c.ref, n, v, c.name, c.version)
		}
	}
}
