// Package scan builds the technology graph of a commit by running every
// ecosystem parser on every matching file.
package scan

import (
	"fmt"
	"strings"

	"github.com/progeek/kasper/scanner/internal/ecosystems"
	"github.com/progeek/kasper/scanner/internal/ecosystems/cargo"
	"github.com/progeek/kasper/scanner/internal/ecosystems/docker"
	"github.com/progeek/kasper/scanner/internal/ecosystems/gomod"
	"github.com/progeek/kasper/scanner/internal/ecosystems/gradle"
	"github.com/progeek/kasper/scanner/internal/ecosystems/maven"
	"github.com/progeek/kasper/scanner/internal/ecosystems/npm"
	"github.com/progeek/kasper/scanner/internal/ecosystems/poetry"
	"github.com/progeek/kasper/scanner/internal/ecosystems/requirements"
	"github.com/progeek/kasper/scanner/internal/ecosystems/runtimes"
	"github.com/progeek/kasper/scanner/internal/gitsrc"
	"github.com/progeek/kasper/scanner/internal/graph"
	"github.com/progeek/kasper/scanner/internal/model"
)

// MaxFileSize is the largest file the scanner reads.
const MaxFileSize = 20 << 20

// Parsers is the ordered list of all parsers.
var Parsers = []ecosystems.Parser{
	npm.Parser,
	gomod.Parser,
	cargo.Parser,
	poetry.Parser,
	requirements.Parser,
	maven.Parser,
	gradle.Lockfile,
	gradle.Toolchain,
	docker.Parser,
	runtimes.Parser,
}

var excludedDirs = []string{"node_modules", "vendor", ".git", "testdata"}

// Excluded reports whether a repo-relative path lies in a skipped directory.
func Excluded(path string) bool {
	segs := strings.Split(path, "/")
	dirs := segs[:len(segs)-1]
	for i, s := range dirs {
		for _, d := range excludedDirs {
			if s == d {
				return true
			}
		}
		if s == "test" && i+1 < len(dirs) && dirs[i+1] == "fixtures" {
			return true
		}
	}
	return false
}

// Source abstracts file access so the scan can be tested without git.
type Source interface {
	ListFiles(commit string) ([]gitsrc.File, error)
	ReadBlob(oid string) ([]byte, error)
}

// Commit scans the files of commit. Files that fail to parse are reported
// through warn and skipped; git failures abort the scan.
func Commit(src Source, commit string, warn func(string)) ([]model.Technology, error) {
	files, err := src.ListFiles(commit)
	if err != nil {
		return nil, err
	}
	byPath := map[string]gitsrc.File{}
	for _, f := range files {
		if !Excluded(f.Path) {
			byPath[f.Path] = f
		}
	}
	read := func(path string) ([]byte, bool) {
		f, ok := byPath[path]
		if !ok || f.Size > MaxFileSize {
			return nil, false
		}
		data, err := src.ReadBlob(f.OID)
		return data, err == nil
	}

	b := graph.New()
	for _, f := range files {
		if Excluded(f.Path) {
			continue
		}
		var matched []ecosystems.Parser
		for _, p := range Parsers {
			if p.Match(f.Path) {
				matched = append(matched, p)
			}
		}
		if len(matched) == 0 {
			continue
		}
		if f.Size > MaxFileSize {
			warn(fmt.Sprintf("skipping %s: larger than 20 MB", f.Path))
			continue
		}
		data, err := src.ReadBlob(f.OID)
		if err != nil {
			return nil, err
		}
		for _, p := range matched {
			techs, err := p.Parse(ecosystems.Input{Path: f.Path, Data: data, ReadFile: read})
			if err != nil {
				warn(fmt.Sprintf("skipping %s (%s parser): %v", f.Path, p.Name, err))
				continue
			}
			b.Add(techs)
		}
	}
	return b.Technologies(), nil
}
