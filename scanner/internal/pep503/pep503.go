// Package pep503 normalizes Python package names.
package pep503

import (
	"regexp"
	"strings"
)

var sep = regexp.MustCompile(`[-_.]+`)

// Normalize returns the PEP 503 normalized form of a project name.
func Normalize(name string) string {
	return strings.ToLower(sep.ReplaceAllString(strings.TrimSpace(name), "-"))
}

var leadingName = regexp.MustCompile(`^\s*([A-Za-z0-9][A-Za-z0-9._-]*)`)

// RequirementName extracts and normalizes the project name from a PEP 508
// requirement string such as "requests[socks]>=2.0; python_version>'3'".
func RequirementName(req string) string {
	m := leadingName.FindStringSubmatch(req)
	if m == nil {
		return ""
	}
	return Normalize(m[1])
}
