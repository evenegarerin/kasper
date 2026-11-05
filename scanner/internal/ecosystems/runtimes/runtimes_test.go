package runtimes

import (
	"testing"

	"github.com/progeek/kasper/scanner/internal/testutil"
)

func TestGolden(t *testing.T) {
	testutil.GoldenParse(t, Parser, "nvmrc", ".nvmrc")
	testutil.GoldenParse(t, Parser, "node-version", ".node-version")
	testutil.GoldenParse(t, Parser, "python-version", ".python-version")
}
