// Package gradle parses gradle.lockfile dependency locks and best-effort
// Java toolchain declarations in build.gradle(.kts).
package gradle

import (
	"regexp"
	"strings"

	"github.com/progeek/kasper/scanner/internal/ecosystems"
	"github.com/progeek/kasper/scanner/internal/model"
	"github.com/progeek/kasper/scanner/internal/purl"
)

// Lockfile handles gradle.lockfile.
var Lockfile = ecosystems.Parser{
	Name:  "gradle-lockfile",
	Match: func(p string) bool { return ecosystems.Base(p) == "gradle.lockfile" },
	Parse: parseLockfile,
}

// Toolchain handles build.gradle and build.gradle.kts.
var Toolchain = ecosystems.Parser{
	Name: "gradle-toolchain",
	Match: func(p string) bool {
		b := ecosystems.Base(p)
		return b == "build.gradle" || b == "build.gradle.kts"
	},
	Parse: parseToolchain,
}

func parseLockfile(in ecosystems.Input) ([]model.Tech, error) {
	var techs []model.Tech
	for _, line := range strings.Split(string(in.Data), "\n") {
		line = strings.TrimSpace(line)
		if line == "" || strings.HasPrefix(line, "#") {
			continue
		}
		coord, _, _ := strings.Cut(line, "=")
		parts := strings.Split(coord, ":")
		if len(parts) != 3 || parts[0] == "" || parts[1] == "" || parts[2] == "" {
			continue // includes "empty=..."
		}
		g, a, v := parts[0], parts[1], parts[2]
		techs = append(techs, model.Tech{
			Kind:      model.KindPackage,
			Ecosystem: model.EcoMaven,
			Name:      g + ":" + a,
			Version:   v,
			Purl:      purl.New("maven", g+"/"+a, v),
			Direct:    model.Bool(false),
			Source:    in.Path,
		})
	}
	return techs, nil
}

var toolchainRe = []*regexp.Regexp{
	regexp.MustCompile(`JavaLanguageVersion\s*\.\s*of\s*\(\s*["']?(\d+)["']?\s*\)`),
	regexp.MustCompile(`jvmToolchain\s*\(\s*(\d+)\s*\)`),
}

func parseToolchain(in ecosystems.Input) ([]model.Tech, error) {
	var techs []model.Tech
	seen := map[string]bool{}
	for _, re := range toolchainRe {
		for _, m := range re.FindAllStringSubmatch(string(in.Data), -1) {
			if seen[m[1]] {
				continue
			}
			seen[m[1]] = true
			techs = append(techs, model.Tech{
				Kind:      model.KindRuntime,
				Ecosystem: model.EcoRuntime,
				Name:      "java",
				Version:   m[1],
				Source:    in.Path,
			})
		}
	}
	return techs, nil
}
