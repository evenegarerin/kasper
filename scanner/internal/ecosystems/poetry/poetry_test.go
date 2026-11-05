package poetry

import (
	"testing"

	"github.com/progeek/kasper/scanner/internal/testutil"
)

func TestGolden(t *testing.T) {
	testutil.GoldenParse(t, Parser, "with-pyproject", "poetry.lock")
	testutil.GoldenParse(t, Parser, "without-pyproject", "poetry.lock")
}

func TestPEP621Project(t *testing.T) {
	got := directDeps([]byte(`[project]
dependencies = ["Django>=4.2", "my_lib[extra] ; python_version > '3.8'"]
[project.optional-dependencies]
docs = ["Sphinx.Theme==1.0"]
`))
	for _, n := range []string{"django", "my-lib", "sphinx-theme"} {
		if !got[n] {
			t.Errorf("missing %s in %v", n, got)
		}
	}
}
