package testutil

import (
	"os"
	"path/filepath"
	"testing"

	"github.com/progeek/kasper/scanner/internal/ecosystems"
	"github.com/progeek/kasper/scanner/internal/graph"
	"github.com/progeek/kasper/scanner/internal/model"
)

// Parse runs p on testdata/<dir>/<rel>, reporting rel as the repo path.
// Other files under testdata/<dir> are visible through Input.ReadFile.
func Parse(t *testing.T, p ecosystems.Parser, dir, rel string) []model.Tech {
	t.Helper()
	root := filepath.Join("testdata", dir)
	data, err := os.ReadFile(filepath.Join(root, filepath.FromSlash(rel)))
	if err != nil {
		t.Fatal(err)
	}
	if !p.Match(rel) {
		t.Fatalf("parser %s does not match %s", p.Name, rel)
	}
	techs, err := p.Parse(ecosystems.Input{
		Path: rel,
		Data: data,
		ReadFile: func(path string) ([]byte, bool) {
			b, err := os.ReadFile(filepath.Join(root, filepath.FromSlash(path)))
			return b, err == nil
		},
	})
	if err != nil {
		t.Fatalf("parse %s: %v", rel, err)
	}
	return techs
}

// GoldenParse parses testdata/<dir>/<rel>, merges the result into a graph
// and compares it with testdata/<dir>.golden.
func GoldenParse(t *testing.T, p ecosystems.Parser, dir, rel string) {
	t.Helper()
	Golden(t, dir, graph.Build(Parse(t, p, dir, rel)))
}
