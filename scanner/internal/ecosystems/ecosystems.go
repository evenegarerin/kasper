// Package ecosystems defines the contract shared by all file parsers. Each
// ecosystem lives in its own sub-package and exports one or more Parser
// values.
package ecosystems

import (
	"path"
	"strings"

	"github.com/progeek/kasper/scanner/internal/model"
)

// Input is one file to parse.
type Input struct {
	// Path is the repo-relative path with forward slashes.
	Path string
	// Data is the file content at the scanned commit.
	Data []byte
	// ReadFile reads another repo-relative file at the same commit. It
	// returns false if the file does not exist. May be nil.
	ReadFile func(path string) ([]byte, bool)
}

// Read is a nil-safe wrapper around ReadFile.
func (in Input) Read(p string) ([]byte, bool) {
	if in.ReadFile == nil {
		return nil, false
	}
	return in.ReadFile(p)
}

// Parser extracts technologies from files whose path matches.
type Parser struct {
	Name  string
	Match func(path string) bool
	Parse func(in Input) ([]model.Tech, error)
}

// Base returns the last path element of a repo-relative path.
func Base(p string) string { return path.Base(p) }

// Dir returns the directory of a repo-relative path, "" for the root.
func Dir(p string) string {
	d := path.Dir(p)
	if d == "." {
		return ""
	}
	return d
}

// Join joins a directory from Dir with a file name.
func Join(dir, name string) string {
	if dir == "" {
		return name
	}
	return dir + "/" + name
}

// FirstLine returns the first non-empty line that is not a "#" comment,
// trimmed of surrounding whitespace.
func FirstLine(data []byte) string {
	for _, l := range strings.Split(string(data), "\n") {
		l = strings.TrimSpace(l)
		if l != "" && !strings.HasPrefix(l, "#") {
			return l
		}
	}
	return ""
}
