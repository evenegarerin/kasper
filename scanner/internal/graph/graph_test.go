package graph

import (
	"reflect"
	"testing"

	"github.com/progeek/kasper/scanner/internal/model"
)

func pkg(name, version string, direct *bool, source string, deps ...int) model.Tech {
	return model.Tech{Kind: model.KindPackage, Ecosystem: model.EcoNpm, Name: name, Version: version, Direct: direct, Source: source, DependsOn: deps}
}

func TestMergeAcrossFiles(t *testing.T) {
	f, tr := model.Bool(false), model.Bool(true)
	a := []model.Tech{
		pkg("express", "4.18.2", tr, "a/package-lock.json", 1),
		pkg("debug", "2.6.9", f, "a/package-lock.json"),
	}
	b := []model.Tech{
		pkg("debug", "2.6.9", tr, "b/package-lock.json", 1, 2),
		pkg("ms", "2.0.0", f, "b/package-lock.json"),
		pkg("ms", "2.0.0", f, "b/package-lock.json"), // duplicate inside one file
		pkg("express", "4.18.2", f, "b/package-lock.json", 0),
	}
	got := Build(a, b)
	if len(got) != 3 {
		t.Fatalf("got %d nodes, want 3: %+v", len(got), got)
	}
	want := []struct {
		id, name, source string
		direct           bool
		deps             []string
	}{
		{"n1", "express", "a/package-lock.json", true, []string{"n2"}},
		{"n2", "debug", "a/package-lock.json", true, []string{"n3"}},
		{"n3", "ms", "b/package-lock.json", false, nil},
	}
	for i, w := range want {
		g := got[i]
		if g.ID != w.id || g.Name != w.name || g.Source != w.source || g.Direct == nil || *g.Direct != w.direct || !reflect.DeepEqual(g.DependsOn, w.deps) {
			t.Errorf("node %d = %+v (direct %v), want %+v", i, g, deref(g.Direct), w)
		}
	}
}

func TestDifferentVersionsOrKindsStaySeparate(t *testing.T) {
	got := Build(
		[]model.Tech{pkg("ms", "2.0.0", nil, "x"), pkg("ms", "2.1.2", nil, "x")},
		[]model.Tech{{Kind: model.KindRuntime, Ecosystem: model.EcoRuntime, Name: "ms", Version: "2.0.0"}},
	)
	if len(got) != 3 {
		t.Fatalf("got %d nodes, want 3", len(got))
	}
	ids := map[string]bool{}
	for _, n := range got {
		if ids[n.ID] {
			t.Fatalf("duplicate id %s", n.ID)
		}
		ids[n.ID] = true
	}
}

func TestDirectMerge(t *testing.T) {
	cases := []struct {
		a, b *bool
		want *bool
	}{
		{nil, nil, nil},
		{nil, model.Bool(false), model.Bool(false)},
		{model.Bool(false), model.Bool(true), model.Bool(true)},
		{model.Bool(true), nil, model.Bool(true)},
	}
	for _, c := range cases {
		got := Build([]model.Tech{pkg("x", "1", c.a, "s")}, []model.Tech{pkg("x", "1", c.b, "s")})[0].Direct
		if deref(got) != deref(c.want) {
			t.Errorf("merge(%v, %v) = %v, want %v", deref(c.a), deref(c.b), deref(got), deref(c.want))
		}
	}
}

func TestSelfEdgesDropped(t *testing.T) {
	got := Build([]model.Tech{pkg("x", "1", nil, "s", 1), pkg("x", "1", nil, "s")})
	if len(got) != 1 || len(got[0].DependsOn) != 0 {
		t.Fatalf("got %+v", got)
	}
}

func deref(b *bool) string {
	if b == nil {
		return "nil"
	}
	if *b {
		return "true"
	}
	return "false"
}
