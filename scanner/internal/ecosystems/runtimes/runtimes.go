// Package runtimes parses runtime version files: .nvmrc, .node-version and
// .python-version.
package runtimes

import (
	"strings"

	"github.com/progeek/kasper/scanner/internal/ecosystems"
	"github.com/progeek/kasper/scanner/internal/model"
)

// Parser handles .nvmrc, .node-version and .python-version.
var Parser = ecosystems.Parser{
	Name: "runtimes",
	Match: func(p string) bool {
		switch ecosystems.Base(p) {
		case ".nvmrc", ".node-version", ".python-version":
			return true
		}
		return false
	},
	Parse: parse,
}

func parse(in ecosystems.Input) ([]model.Tech, error) {
	rt := func(name, version string) model.Tech {
		return model.Tech{Kind: model.KindRuntime, Ecosystem: model.EcoRuntime, Name: name, Version: version, Source: in.Path}
	}
	if ecosystems.Base(in.Path) == ".python-version" {
		// pyenv allows several versions, one per line.
		var techs []model.Tech
		for _, l := range strings.Split(string(in.Data), "\n") {
			l = strings.TrimSpace(l)
			if l == "" || strings.HasPrefix(l, "#") || l == "system" {
				continue
			}
			techs = append(techs, rt("python", l))
		}
		return techs, nil
	}
	v := ecosystems.FirstLine(in.Data)
	if f := strings.Fields(v); len(f) > 0 {
		v = f[0]
	}
	v = strings.TrimPrefix(strings.TrimPrefix(v, "v"), "V")
	if v == "" {
		return nil, nil
	}
	return []model.Tech{rt("nodejs", v)}, nil
}
