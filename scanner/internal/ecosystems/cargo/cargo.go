// Package cargo parses Cargo.lock files.
package cargo

import (
	"strings"

	"github.com/BurntSushi/toml"

	"github.com/progeek/kasper/scanner/internal/ecosystems"
	"github.com/progeek/kasper/scanner/internal/model"
	"github.com/progeek/kasper/scanner/internal/purl"
)

// Parser handles Cargo.lock.
var Parser = ecosystems.Parser{
	Name:  "cargo",
	Match: func(p string) bool { return ecosystems.Base(p) == "Cargo.lock" },
	Parse: parse,
}

type pkg struct {
	Name         string   `toml:"name"`
	Version      string   `toml:"version"`
	Source       string   `toml:"source"`
	Dependencies []string `toml:"dependencies"`
}

type lockfile struct {
	Package []pkg `toml:"package"`
}

func parse(in ecosystems.Input) ([]model.Tech, error) {
	var lf lockfile
	if _, err := toml.Decode(string(in.Data), &lf); err != nil {
		return nil, err
	}

	// Root packages (workspace members / path deps) have no source and are
	// not reported; all others become nodes.
	idx := make([]int, len(lf.Package))
	var techs []model.Tech
	for i, p := range lf.Package {
		if p.Source == "" {
			idx[i] = -1
			continue
		}
		idx[i] = len(techs)
		techs = append(techs, model.Tech{
			Kind:      model.KindPackage,
			Ecosystem: model.EcoCrates,
			Name:      p.Name,
			Version:   p.Version,
			Purl:      purl.New("cargo", p.Name, p.Version),
			Direct:    model.Bool(false),
			Source:    in.Path,
		})
	}

	for i, p := range lf.Package {
		for _, d := range p.Dependencies {
			j, ok := find(lf.Package, d)
			if !ok || idx[j] < 0 {
				continue
			}
			if idx[i] < 0 {
				techs[idx[j]].Direct = model.Bool(true)
			} else {
				techs[idx[i]].DependsOn = append(techs[idx[i]].DependsOn, idx[j])
			}
		}
	}
	return techs, nil
}

// find resolves a dependency reference: "name", "name version" or
// "name version (source)".
func find(pkgs []pkg, ref string) (int, bool) {
	f := strings.Fields(ref)
	if len(f) == 0 {
		return 0, false
	}
	name := f[0]
	version := ""
	if len(f) > 1 {
		version = f[1]
	}
	source := ""
	if len(f) > 2 {
		source = strings.TrimSuffix(strings.TrimPrefix(strings.Join(f[2:], " "), "("), ")")
	}
	found := -1
	for i, p := range pkgs {
		if p.Name != name || (version != "" && p.Version != version) || (source != "" && p.Source != source) {
			continue
		}
		if found >= 0 {
			return 0, false // ambiguous
		}
		found = i
	}
	return found, found >= 0
}
