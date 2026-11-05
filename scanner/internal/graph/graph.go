// Package graph merges per-file parser results into one de-duplicated
// technology graph with payload-unique node ids.
package graph

import (
	"sort"
	"strconv"

	"github.com/progeek/kasper/scanner/internal/model"
)

type node struct {
	tech model.Tech
	deps map[int]struct{}
}

// Builder accumulates parser results. The zero value is not usable; use New.
type Builder struct {
	nodes []*node
	index map[string]int
}

// New returns an empty Builder.
func New() *Builder {
	return &Builder{index: map[string]int{}}
}

// Add merges one parser result. Identical technologies (same kind,
// ecosystem, name and version) collapse into one node: dependsOn is unioned,
// direct is true if any occurrence is direct, and the first source is kept.
func (b *Builder) Add(techs []model.Tech) {
	global := make([]int, len(techs))
	for i, t := range techs {
		key := t.Key()
		g, ok := b.index[key]
		if !ok {
			g = len(b.nodes)
			b.index[key] = g
			nt := t
			nt.DependsOn = nil
			b.nodes = append(b.nodes, &node{tech: nt, deps: map[int]struct{}{}})
		} else {
			n := b.nodes[g]
			n.tech.Direct = mergeDirect(n.tech.Direct, t.Direct)
			if n.tech.Purl == "" {
				n.tech.Purl = t.Purl
			}
		}
		global[i] = g
	}
	for i, t := range techs {
		from := global[i]
		for _, d := range t.DependsOn {
			if d < 0 || d >= len(techs) {
				continue
			}
			to := global[d]
			if to != from {
				b.nodes[from].deps[to] = struct{}{}
			}
		}
	}
}

func mergeDirect(a, b *bool) *bool {
	switch {
	case a == nil:
		return b
	case b == nil:
		return a
	default:
		return model.Bool(*a || *b)
	}
}

// Technologies returns the merged nodes with ids n1, n2, ... in first-seen
// order. dependsOn lists are sorted by id.
func (b *Builder) Technologies() []model.Technology {
	out := make([]model.Technology, 0, len(b.nodes))
	for i, n := range b.nodes {
		t := model.Technology{
			ID:        id(i),
			Kind:      n.tech.Kind,
			Ecosystem: n.tech.Ecosystem,
			Name:      n.tech.Name,
			Version:   n.tech.Version,
			Purl:      n.tech.Purl,
			Direct:    n.tech.Direct,
			Source:    n.tech.Source,
		}
		if len(n.deps) > 0 {
			deps := make([]int, 0, len(n.deps))
			for d := range n.deps {
				deps = append(deps, d)
			}
			sort.Ints(deps)
			for _, d := range deps {
				t.DependsOn = append(t.DependsOn, id(d))
			}
		}
		out = append(out, t)
	}
	return out
}

func id(i int) string { return "n" + strconv.Itoa(i+1) }

// Build is a convenience wrapper that merges several parser results.
func Build(results ...[]model.Tech) []model.Technology {
	b := New()
	for _, r := range results {
		b.Add(r)
	}
	return b.Technologies()
}
