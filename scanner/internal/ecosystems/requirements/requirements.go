// Package requirements parses pip requirements*.txt files. Only exactly
// pinned ("==") requirements are reported.
package requirements

import (
	"regexp"
	"strings"

	"github.com/progeek/kasper/scanner/internal/ecosystems"
	"github.com/progeek/kasper/scanner/internal/model"
	"github.com/progeek/kasper/scanner/internal/pep503"
	"github.com/progeek/kasper/scanner/internal/purl"
)

// Parser handles requirements*.txt.
var Parser = ecosystems.Parser{
	Name: "requirements",
	Match: func(p string) bool {
		b := ecosystems.Base(p)
		return strings.HasPrefix(b, "requirements") && strings.HasSuffix(b, ".txt")
	},
	Parse: parse,
}

// name[extras] == version
var pinned = regexp.MustCompile(`^([A-Za-z0-9][A-Za-z0-9._-]*)\s*(?:\[[^\]]*\])?\s*==\s*([^\s;,=*]+)\s*(?:$|[;,\s])`)

func parse(in ecosystems.Input) ([]model.Tech, error) {
	var techs []model.Tech
	text := strings.ReplaceAll(string(in.Data), "\r\n", "\n")
	text = strings.ReplaceAll(text, "\\\n", " ") // line continuations
	for _, line := range strings.Split(text, "\n") {
		if i := strings.Index(line, "#"); i >= 0 && (i == 0 || line[i-1] == ' ' || line[i-1] == '\t') {
			line = line[:i]
		}
		line = strings.TrimSpace(line)
		if line == "" || strings.HasPrefix(line, "-") {
			continue // blank, option, -r/-c/-e
		}
		m := pinned.FindStringSubmatch(line)
		if m == nil {
			continue
		}
		name := pep503.Normalize(m[1])
		techs = append(techs, model.Tech{
			Kind:      model.KindPackage,
			Ecosystem: model.EcoPyPI,
			Name:      name,
			Version:   m[2],
			Purl:      purl.New("pypi", name, m[2]),
			Direct:    model.Bool(true),
			Source:    in.Path,
		})
	}
	return techs, nil
}
