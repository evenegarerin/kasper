package gradle

import (
	"testing"

	"github.com/progeek/kasper/scanner/internal/testutil"
)

func TestGolden(t *testing.T) {
	testutil.GoldenParse(t, Lockfile, "lockfile", "gradle.lockfile")
	testutil.GoldenParse(t, Toolchain, "groovy", "build.gradle")
	testutil.GoldenParse(t, Toolchain, "kts", "build.gradle.kts")
}
