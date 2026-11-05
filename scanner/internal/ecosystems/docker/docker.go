// Package docker extracts base images from Dockerfiles.
package docker

import (
	"regexp"
	"strings"

	"github.com/progeek/kasper/scanner/internal/ecosystems"
	"github.com/progeek/kasper/scanner/internal/model"
)

// Parser handles Dockerfile, *.Dockerfile and Dockerfile.*.
var Parser = ecosystems.Parser{
	Name:  "docker",
	Match: match,
	Parse: parse,
}

func match(p string) bool {
	b := ecosystems.Base(p)
	return b == "Dockerfile" || strings.HasSuffix(b, ".Dockerfile") || strings.HasPrefix(b, "Dockerfile.")
}

func parse(in ecosystems.Input) ([]model.Tech, error) {
	args := map[string]string{} // global ARGs (before the first FROM) with defaults
	stages := map[string]bool{} // stage names defined by earlier FROMs
	seenFrom := false
	var techs []model.Tech

	for _, inst := range instructions(string(in.Data)) {
		fields := strings.Fields(inst)
		if len(fields) == 0 {
			continue
		}
		switch strings.ToUpper(fields[0]) {
		case "ARG":
			if seenFrom {
				continue // stage-scoped ARGs are not visible to FROM
			}
			for _, f := range fields[1:] {
				if name, val, ok := strings.Cut(f, "="); ok {
					args[name] = unquote(val)
				}
			}
		case "FROM":
			seenFrom = true
			var rest []string
			for _, f := range fields[1:] {
				if !strings.HasPrefix(f, "--") {
					rest = append(rest, f)
				}
			}
			if len(rest) == 0 {
				continue
			}
			alias := ""
			if len(rest) >= 3 && strings.EqualFold(rest[1], "AS") {
				alias = strings.ToLower(rest[2])
			}
			if t, ok := fromImage(rest[0], args, stages); ok {
				t.Source = in.Path
				techs = append(techs, t)
			}
			if alias != "" {
				stages[alias] = true
			}
		}
	}
	return techs, nil
}

func fromImage(raw string, args map[string]string, stages map[string]bool) (model.Tech, bool) {
	image, ok := expand(raw, args)
	if !ok || image == "" {
		return model.Tech{}, false
	}
	lower := strings.ToLower(image)
	if lower == "scratch" || stages[lower] {
		return model.Tech{}, false
	}
	name, version := splitRef(image)
	return model.Tech{
		Kind:      model.KindContainerImage,
		Ecosystem: model.EcoDocker,
		Name:      name,
		Version:   version,
	}, true
}

// instructions joins continuation lines and drops comments and blank lines.
func instructions(text string) []string {
	var out []string
	var cur strings.Builder
	cont := false
	for _, line := range strings.Split(strings.ReplaceAll(text, "\r\n", "\n"), "\n") {
		trimmed := strings.TrimSpace(line)
		if strings.HasPrefix(trimmed, "#") || (trimmed == "" && cont) {
			continue // comments (also inside continuations) and blank continuation lines
		}
		if strings.HasSuffix(trimmed, "\\") {
			cur.WriteString(strings.TrimSuffix(trimmed, "\\"))
			cur.WriteByte(' ')
			cont = true
			continue
		}
		cur.WriteString(trimmed)
		if s := strings.TrimSpace(cur.String()); s != "" {
			out = append(out, s)
		}
		cur.Reset()
		cont = false
	}
	if s := strings.TrimSpace(cur.String()); s != "" {
		out = append(out, s)
	}
	return out
}

var varRef = regexp.MustCompile(`\$(?:\{([A-Za-z_][A-Za-z0-9_]*)(?::?-([^}]*))?\}|([A-Za-z_][A-Za-z0-9_]*))`)

// expand substitutes $VAR, ${VAR} and ${VAR:-default}. It reports false if a
// variable has no value.
func expand(s string, args map[string]string) (string, bool) {
	ok := true
	out := varRef.ReplaceAllStringFunc(s, func(m string) string {
		sub := varRef.FindStringSubmatch(m)
		name := sub[1] + sub[3]
		if v, found := args[name]; found && v != "" {
			return v
		}
		if strings.Contains(m, "-") && sub[1] != "" {
			return sub[2]
		}
		ok = false
		return m
	})
	return out, ok
}

func unquote(s string) string {
	if len(s) >= 2 && (s[0] == '"' && s[len(s)-1] == '"' || s[0] == '\'' && s[len(s)-1] == '\'') {
		return s[1 : len(s)-1]
	}
	return s
}

// splitRef splits an image reference into a normalized name and a version:
// the tag, else the digest, else "latest".
func splitRef(ref string) (name, version string) {
	name = ref
	digest := ""
	if i := strings.Index(name, "@"); i >= 0 {
		name, digest = name[:i], name[i+1:]
	}
	tag := ""
	if i := strings.LastIndex(name, ":"); i > strings.LastIndex(name, "/") {
		name, tag = name[:i], name[i+1:]
	}
	for _, p := range []string{"docker.io/library/", "index.docker.io/library/", "docker.io/", "index.docker.io/", "library/"} {
		if strings.HasPrefix(name, p) && len(name) > len(p) {
			name = name[len(p):]
			break
		}
	}
	switch {
	case tag != "":
		version = tag
	case digest != "":
		version = digest
	default:
		version = "latest"
	}
	return name, version
}
