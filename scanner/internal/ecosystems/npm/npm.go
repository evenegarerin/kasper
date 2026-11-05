// Package npm parses package-lock.json (lockfileVersion 2 and 3).
package npm

import (
	"encoding/json"
	"fmt"
	"sort"
	"strings"

	"github.com/progeek/kasper/scanner/internal/ecosystems"
	"github.com/progeek/kasper/scanner/internal/model"
	"github.com/progeek/kasper/scanner/internal/purl"
)

// Parser handles package-lock.json.
var Parser = ecosystems.Parser{
	Name:  "npm",
	Match: func(p string) bool { return ecosystems.Base(p) == "package-lock.json" },
	Parse: parse,
}

type entry struct {
	Name                 string            `json:"name"`
	Version              string            `json:"version"`
	Link                 bool              `json:"link"`
	Resolved             string            `json:"resolved"`
	Dependencies         map[string]string `json:"dependencies"`
	DevDependencies      map[string]string `json:"devDependencies"`
	OptionalDependencies map[string]string `json:"optionalDependencies"`
	PeerDependencies     map[string]string `json:"peerDependencies"`
}

type lockfile struct {
	LockfileVersion int              `json:"lockfileVersion"`
	Packages        map[string]entry `json:"packages"`
}

const nm = "node_modules/"

func parse(in ecosystems.Input) ([]model.Tech, error) {
	var lf lockfile
	if err := json.Unmarshal(in.Data, &lf); err != nil {
		return nil, err
	}
	if lf.Packages == nil {
		return nil, fmt.Errorf("unsupported lockfileVersion %d (no \"packages\" map)", lf.LockfileVersion)
	}

	keys := make([]string, 0, len(lf.Packages))
	for k := range lf.Packages {
		keys = append(keys, k)
	}
	sort.Strings(keys)

	// One node per installed package (node_modules path).
	var techs []model.Tech
	idx := map[string]int{}
	for _, k := range keys {
		e := lf.Packages[k]
		if !isInstalled(k) || e.Link || e.Version == "" {
			continue
		}
		name := e.Name
		if name == "" {
			name = k[strings.LastIndex(k, nm)+len(nm):]
		}
		idx[k] = len(techs)
		techs = append(techs, model.Tech{
			Kind:      model.KindPackage,
			Ecosystem: model.EcoNpm,
			Name:      name,
			Version:   e.Version,
			Purl:      purl.New("npm", name, e.Version),
			Direct:    model.Bool(false),
			Source:    in.Path,
		})
	}

	for _, k := range keys {
		e := lf.Packages[k]
		if e.Link {
			continue
		}
		if !isInstalled(k) {
			// Root ("") or a workspace package: its dependencies are direct.
			for _, d := range depNames(e, true) {
				if i, ok := resolve(lf.Packages, idx, k, d); ok {
					techs[i].Direct = model.Bool(true)
				}
			}
			continue
		}
		from, ok := idx[k]
		if !ok {
			continue
		}
		for _, d := range depNames(e, false) {
			if i, ok := resolve(lf.Packages, idx, k, d); ok {
				techs[from].DependsOn = append(techs[from].DependsOn, i)
			}
		}
	}
	return techs, nil
}

// isInstalled reports whether a packages key is a node_modules install path
// (as opposed to the root "" or a workspace source directory).
func isInstalled(k string) bool {
	return strings.HasPrefix(k, nm) || strings.Contains(k, "/"+nm)
}

func depNames(e entry, withDev bool) []string {
	set := map[string]struct{}{}
	for _, m := range []map[string]string{e.Dependencies, e.OptionalDependencies, e.PeerDependencies} {
		for n := range m {
			set[n] = struct{}{}
		}
	}
	if withDev {
		for n := range e.DevDependencies {
			set[n] = struct{}{}
		}
	}
	out := make([]string, 0, len(set))
	for n := range set {
		out = append(out, n)
	}
	sort.Strings(out)
	return out
}

// resolve finds the install path of dependency dep as required from package
// path from, following Node's nested node_modules lookup, and returns its
// node index. Links to workspace packages are not nodes and resolve to false.
func resolve(pkgs map[string]entry, idx map[string]int, from, dep string) (int, bool) {
	dir := from
	for {
		cand := nm + dep
		if dir != "" {
			cand = dir + "/" + cand
		}
		if e, ok := pkgs[cand]; ok {
			if e.Link {
				return 0, false
			}
			i, ok := idx[cand]
			return i, ok
		}
		if dir == "" {
			return 0, false
		}
		// Strip the trailing "node_modules/<name>" (name may be scoped).
		j := strings.LastIndex(dir, nm)
		if j < 0 {
			// Workspace directory: fall back to the root.
			dir = ""
			continue
		}
		dir = strings.TrimSuffix(dir[:j], "/")
	}
}
