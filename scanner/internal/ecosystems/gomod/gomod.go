// Package gomod parses go.mod files.
package gomod

import (
	"strconv"
	"strings"

	"github.com/progeek/kasper/scanner/internal/ecosystems"
	"github.com/progeek/kasper/scanner/internal/model"
	"github.com/progeek/kasper/scanner/internal/purl"
)

// Parser handles go.mod.
var Parser = ecosystems.Parser{
	Name:  "gomod",
	Match: func(p string) bool { return ecosystems.Base(p) == "go.mod" },
	Parse: parse,
}

func parse(in ecosystems.Input) ([]model.Tech, error) {
	var techs []model.Tech
	inRequire := false
	for _, raw := range strings.Split(string(in.Data), "\n") {
		line, comment := splitComment(raw)
		fields := strings.Fields(line)
		if inRequire {
			if len(fields) == 1 && fields[0] == ")" {
				inRequire = false
				continue
			}
			if t, ok := require(fields, comment, in.Path); ok {
				techs = append(techs, t)
			}
			continue
		}
		if len(fields) == 0 {
			continue
		}
		switch fields[0] {
		case "go":
			if len(fields) == 2 {
				techs = append(techs, model.Tech{
					Kind:      model.KindRuntime,
					Ecosystem: model.EcoRuntime,
					Name:      "go",
					Version:   fields[1],
					Source:    in.Path,
				})
			}
		case "require":
			if len(fields) == 2 && fields[1] == "(" {
				inRequire = true
				continue
			}
			if t, ok := require(fields[1:], comment, in.Path); ok {
				techs = append(techs, t)
			}
		}
	}
	return techs, nil
}

func require(fields []string, comment, source string) (model.Tech, bool) {
	if len(fields) != 2 {
		return model.Tech{}, false
	}
	mod := unquote(fields[0])
	ver := unquote(fields[1])
	if mod == "" || ver == "" {
		return model.Tech{}, false
	}
	indirect := false
	for _, f := range strings.FieldsFunc(comment, func(r rune) bool { return r == ' ' || r == '\t' || r == ';' }) {
		if f == "indirect" {
			indirect = true
		}
	}
	return model.Tech{
		Kind:      model.KindPackage,
		Ecosystem: model.EcoGo,
		Name:      mod,
		Version:   ver,
		Purl:      purl.New("golang", mod, ver),
		Direct:    model.Bool(!indirect),
		Source:    source,
	}, true
}

func splitComment(line string) (code, comment string) {
	if i := strings.Index(line, "//"); i >= 0 {
		return line[:i], strings.TrimSpace(line[i+2:])
	}
	return line, ""
}

func unquote(s string) string {
	if strings.HasPrefix(s, `"`) || strings.HasPrefix(s, "`") {
		if u, err := strconv.Unquote(s); err == nil {
			return u
		}
	}
	return s
}
