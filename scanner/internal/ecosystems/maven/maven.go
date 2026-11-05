// Package maven parses pom.xml files (direct dependencies only).
package maven

import (
	"bytes"
	"encoding/xml"
	"io"
	"regexp"
	"strings"

	"github.com/progeek/kasper/scanner/internal/ecosystems"
	"github.com/progeek/kasper/scanner/internal/model"
	"github.com/progeek/kasper/scanner/internal/purl"
)

// Parser handles pom.xml.
var Parser = ecosystems.Parser{
	Name:  "maven",
	Match: func(p string) bool { return ecosystems.Base(p) == "pom.xml" },
	Parse: parse,
}

type dependency struct {
	GroupID    string `xml:"groupId"`
	ArtifactID string `xml:"artifactId"`
	Version    string `xml:"version"`
}

type property struct {
	XMLName xml.Name
	Value   string `xml:",chardata"`
}

type project struct {
	GroupID string `xml:"groupId"`
	Version string `xml:"version"`
	Parent  struct {
		GroupID string `xml:"groupId"`
		Version string `xml:"version"`
	} `xml:"parent"`
	Properties struct {
		Entries []property `xml:",any"`
	} `xml:"properties"`
	Dependencies struct {
		Dependency []dependency `xml:"dependency"`
	} `xml:"dependencies"`
}

func parse(in ecosystems.Input) ([]model.Tech, error) {
	var p project
	if err := decode(in.Data, &p); err != nil {
		return nil, err
	}

	props := map[string]string{}
	for _, e := range p.Properties.Entries {
		props[e.XMLName.Local] = strings.TrimSpace(e.Value)
	}
	groupID := firstNonEmpty(p.GroupID, p.Parent.GroupID)
	version := firstNonEmpty(p.Version, p.Parent.Version)
	for k, v := range map[string]string{
		"project.groupId":        groupID,
		"pom.groupId":            groupID,
		"project.version":        version,
		"pom.version":            version,
		"project.parent.version": p.Parent.Version,
		"project.parent.groupId": p.Parent.GroupID,
	} {
		if _, ok := props[k]; !ok && v != "" {
			props[k] = v
		}
	}
	r := resolver{props: props}

	var techs []model.Tech
	for _, d := range p.Dependencies.Dependency {
		g, okG := r.resolve(d.GroupID)
		a, okA := r.resolve(d.ArtifactID)
		v, okV := r.resolve(d.Version)
		if !okG || !okA || !okV || g == "" || a == "" || v == "" {
			continue
		}
		techs = append(techs, model.Tech{
			Kind:      model.KindPackage,
			Ecosystem: model.EcoMaven,
			Name:      g + ":" + a,
			Version:   v,
			Purl:      purl.New("maven", g+"/"+a, v),
			Direct:    model.Bool(true),
			Source:    in.Path,
		})
	}

	for _, k := range []string{"maven.compiler.release", "java.version"} {
		if raw, ok := props[k]; ok {
			if v, ok := r.resolve(raw); ok && v != "" {
				techs = append(techs, model.Tech{
					Kind:      model.KindRuntime,
					Ecosystem: model.EcoRuntime,
					Name:      "java",
					Version:   v,
					Source:    in.Path,
				})
				break
			}
		}
	}
	return techs, nil
}

func decode(data []byte, v any) error {
	dec := xml.NewDecoder(bytes.NewReader(data))
	// Accept non-UTF-8 declarations (e.g. ISO-8859-1); pom content we care
	// about is ASCII.
	dec.CharsetReader = func(_ string, r io.Reader) (io.Reader, error) { return r, nil }
	return dec.Decode(v)
}

var ref = regexp.MustCompile(`\$\{([^}]+)\}`)

type resolver struct{ props map[string]string }

// resolve substitutes ${name} references (recursively, bounded). It reports
// false if any reference cannot be resolved.
func (r resolver) resolve(s string) (string, bool) {
	s = strings.TrimSpace(s)
	for i := 0; i < 10 && strings.Contains(s, "${"); i++ {
		ok := true
		s = ref.ReplaceAllStringFunc(s, func(m string) string {
			v, found := r.props[m[2:len(m)-1]]
			if !found {
				ok = false
				return m
			}
			return v
		})
		if !ok {
			return s, false
		}
	}
	return s, !strings.Contains(s, "${")
}

func firstNonEmpty(vals ...string) string {
	for _, v := range vals {
		if v = strings.TrimSpace(v); v != "" {
			return v
		}
	}
	return ""
}
