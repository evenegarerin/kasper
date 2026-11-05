package scan

import (
	"errors"
	"strings"
	"testing"

	"github.com/progeek/kasper/scanner/internal/gitsrc"
)

func TestExcluded(t *testing.T) {
	for p, want := range map[string]bool{
		"package-lock.json":                  false,
		"web/package-lock.json":              false,
		"node_modules/x/package-lock.json":   true,
		"web/node_modules/x/package.json":    true,
		"vendor/github.com/x/go.mod":         true,
		"pkg/testdata/go.mod":                true,
		"test/fixtures/Dockerfile":           true,
		"svc/test/fixtures/a/Dockerfile":     true,
		"test/Dockerfile":                    false,
		"fixtures/Dockerfile":                false,
		"vendor.go":                          false,
		"docs/vendor-notes/requirements.txt": false,
		".git/config":                        true,
	} {
		if got := Excluded(p); got != want {
			t.Errorf("Excluded(%q) = %v, want %v", p, got, want)
		}
	}
}

type fakeSource struct {
	files []gitsrc.File
	blobs map[string]string
}

func (f fakeSource) ListFiles(string) ([]gitsrc.File, error) { return f.files, nil }
func (f fakeSource) ReadBlob(oid string) ([]byte, error) {
	b, ok := f.blobs[oid]
	if !ok {
		return nil, errors.New("missing blob " + oid)
	}
	return []byte(b), nil
}

func TestCommitMonorepoMergeAndSkips(t *testing.T) {
	src := fakeSource{
		files: []gitsrc.File{
			{Path: ".nvmrc", OID: "nvm", Size: 8},
			{Path: "a/Dockerfile", OID: "df", Size: 20},
			{Path: "b/Dockerfile", OID: "df", Size: 20},
			{Path: "big/requirements.txt", OID: "never-read", Size: MaxFileSize + 1},
			{Path: "broken/package-lock.json", OID: "broken", Size: 3},
			{Path: "node_modules/x/.nvmrc", OID: "never-read", Size: 3},
			{Path: "README.md", OID: "never-read", Size: 3},
		},
		blobs: map[string]string{
			"nvm":    "v18.19.0\n",
			"df":     "FROM node:18-alpine\n",
			"broken": "{{{",
		},
	}
	var warnings []string
	techs, err := Commit(src, "c", func(m string) { warnings = append(warnings, m) })
	if err != nil {
		t.Fatal(err)
	}
	if len(techs) != 2 {
		t.Fatalf("got %d technologies, want 2: %+v", len(techs), techs)
	}
	if techs[1].Name != "node" || techs[1].Source != "a/Dockerfile" {
		t.Errorf("docker node not merged with first source: %+v", techs[1])
	}
	joined := strings.Join(warnings, "\n")
	if !strings.Contains(joined, "big/requirements.txt") || !strings.Contains(joined, "broken/package-lock.json") {
		t.Errorf("missing warnings: %q", joined)
	}
}
