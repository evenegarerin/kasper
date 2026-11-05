// Package poetry parses poetry.lock files, using a sibling pyproject.toml
// (if present) to decide which packages are direct dependencies.
package poetry

import (
	"github.com/BurntSushi/toml"

	"github.com/progeek/kasper/scanner/internal/ecosystems"
	"github.com/progeek/kasper/scanner/internal/model"
	"github.com/progeek/kasper/scanner/internal/pep503"
	"github.com/progeek/kasper/scanner/internal/purl"
)

// Parser handles poetry.lock.
var Parser = ecosystems.Parser{
	Name:  "poetry",
	Match: func(p string) bool { return ecosystems.Base(p) == "poetry.lock" },
	Parse: parse,
}

type pkg struct {
	Name         string                 `toml:"name"`
	Version      string                 `toml:"version"`
	Dependencies map[string]interface{} `toml:"dependencies"`
}

type lockfile struct {
	Package []pkg `toml:"package"`
}

func parse(in ecosystems.Input) ([]model.Tech, error) {
	var lf lockfile
	if _, err := toml.Decode(string(in.Data), &lf); err != nil {
		return nil, err
	}

	var direct map[string]bool
	if data, ok := in.Read(ecosystems.Join(ecosystems.Dir(in.Path), "pyproject.toml")); ok {
		direct = directDeps(data)
	}

	byName := map[string][]int{}
	techs := make([]model.Tech, 0, len(lf.Package))
	for _, p := range lf.Package {
		name := pep503.Normalize(p.Name)
		byName[name] = append(byName[name], len(techs))
		techs = append(techs, model.Tech{
			Kind:      model.KindPackage,
			Ecosystem: model.EcoPyPI,
			Name:      name,
			Version:   p.Version,
			Purl:      purl.New("pypi", name, p.Version),
			Direct:    model.Bool(direct[name]),
			Source:    in.Path,
		})
	}
	for i, p := range lf.Package {
		for _, d := range sortedKeys(p.Dependencies) {
			for _, j := range byName[pep503.Normalize(d)] {
				if j != i {
					techs[i].DependsOn = append(techs[i].DependsOn, j)
				}
			}
		}
	}
	return techs, nil
}

type pyproject struct {
	Project struct {
		Dependencies         []string            `toml:"dependencies"`
		OptionalDependencies map[string][]string `toml:"optional-dependencies"`
	} `toml:"project"`
	Tool struct {
		Poetry struct {
			Dependencies    map[string]interface{} `toml:"dependencies"`
			DevDependencies map[string]interface{} `toml:"dev-dependencies"`
			Group           map[string]struct {
				Dependencies map[string]interface{} `toml:"dependencies"`
			} `toml:"group"`
		} `toml:"poetry"`
	} `toml:"tool"`
}

// directDeps returns the normalized names declared in pyproject.toml. A
// malformed pyproject.toml yields an empty set.
func directDeps(data []byte) map[string]bool {
	var pp pyproject
	out := map[string]bool{}
	if _, err := toml.Decode(string(data), &pp); err != nil {
		return out
	}
	add := func(m map[string]interface{}) {
		for n := range m {
			if n != "python" {
				out[pep503.Normalize(n)] = true
			}
		}
	}
	add(pp.Tool.Poetry.Dependencies)
	add(pp.Tool.Poetry.DevDependencies)
	for _, g := range pp.Tool.Poetry.Group {
		add(g.Dependencies)
	}
	reqs := append([]string{}, pp.Project.Dependencies...)
	for _, r := range pp.Project.OptionalDependencies {
		reqs = append(reqs, r...)
	}
	for _, r := range reqs {
		if n := pep503.RequirementName(r); n != "" {
			out[n] = true
		}
	}
	return out
}
