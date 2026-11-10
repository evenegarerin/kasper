package main

import (
	"bytes"
	_ "crypto/sha256"
	"fmt"
	"os"
	"path"
	"path/filepath"
	"regexp"
	"sort"
	"strings"

	"github.com/distribution/reference"
	"github.com/moby/buildkit/frontend/dockerfile/parser"
	yaml "go.yaml.in/yaml/v3"
)

const (
	unresolved  = "\x01"
	placeholder = "kasperunresolvedtag"
)

var (
	composeName  = regexp.MustCompile(`^(docker-)?compose([.-][^/]*)?\.ya?ml$`)
	variableName = regexp.MustCompile(`^[A-Za-z_][A-Za-z0-9_]*`)
	stageNumber  = regexp.MustCompile(`^[0-9]+$`)
)

type image struct{ name, version string }

func main() {
	if len(os.Args) < 2 {
		fmt.Fprintln(os.Stderr, "usage: container-oracle <repo dir> <path>...")
		os.Exit(2)
	}
	repo := os.Args[1]
	for _, manifest := range os.Args[2:] {
		data, err := os.ReadFile(filepath.Join(repo, manifest))
		if err != nil {
			fmt.Fprintf(os.Stderr, "container oracle: %s: %v\n", manifest, err)
			os.Exit(1)
		}
		var images []image
		if composeName.MatchString(path.Base(manifest)) {
			images, err = composeImages(data)
		} else {
			images, err = dockerfileImages(data)
		}
		if err != nil {
			fmt.Fprintf(os.Stderr, "container oracle: %s: %v\n", manifest, err)
			continue
		}
		for _, found := range images {
			fmt.Printf("node\tcontainer-image\tdocker\t%s\t%s\ttrue\t%s\n", found.name, found.version, manifest)
		}
	}
}

func dockerfileImages(data []byte) ([]image, error) {
	result, err := parser.Parse(bytes.NewReader(data))
	if err != nil {
		return nil, err
	}
	escape := byte(result.EscapeToken)
	allStages := map[string]bool{}
	for _, node := range result.AST.Children {
		if args := words(node); strings.EqualFold(node.Value, "from") && len(args) == 3 && strings.EqualFold(args[1], "as") {
			allStages[strings.ToLower(args[2])] = true
		}
	}
	variables := map[string]string{}
	earlierStages := map[string]bool{}
	seenFrom := false
	var images []image
	for _, node := range result.AST.Children {
		switch strings.ToLower(node.Value) {
		case "arg":
			if seenFrom {
				continue
			}
			for _, word := range words(node) {
				key, value, hasValue := strings.Cut(word, "=")
				if hasValue {
					variables[key] = expand(value, variables, escape, true)
				} else {
					delete(variables, key)
				}
			}
		case "from":
			seenFrom = true
			args := words(node)
			if len(args) != 1 && !(len(args) == 3 && strings.EqualFold(args[1], "as")) {
				continue
			}
			ref := expand(args[0], variables, escape, true)
			if strings.Contains(ref, unresolved) || !earlierStages[strings.ToLower(ref)] {
				images = appendImage(images, ref)
			}
			if len(args) == 3 {
				earlierStages[strings.ToLower(args[2])] = true
			}
		case "copy":
			for _, flag := range node.Flags {
				source, ok := strings.CutPrefix(flag, "--from=")
				if !ok || source == "" || strings.Contains(source, "$") || stageNumber.MatchString(source) || allStages[strings.ToLower(source)] {
					continue
				}
				images = appendImage(images, expand(source, variables, escape, true))
			}
		}
	}
	return images, nil
}

func words(node *parser.Node) []string {
	var result []string
	for next := node.Next; next != nil; next = next.Next {
		result = append(result, next.Value)
	}
	return result
}

func composeImages(data []byte) ([]image, error) {
	var document map[string]any
	if err := yaml.Unmarshal(data, &document); err != nil {
		return nil, err
	}
	services, _ := document["services"].(map[string]any)
	names := make([]string, 0, len(services))
	for name := range services {
		names = append(names, name)
	}
	sort.Strings(names)
	var images []image
	for _, name := range names {
		service, _ := services[name].(map[string]any)
		if value, ok := service["image"].(string); ok && value != "" {
			images = appendImage(images, expand(value, nil, 0, false))
		}
	}
	return images, nil
}

func expand(text string, variables map[string]string, escape byte, dockerfile bool) string {
	var out strings.Builder
	inDouble := false
	for i := 0; i < len(text); i++ {
		c := text[i]
		switch {
		case dockerfile && c == escape:
			if i+1 < len(text) {
				next := text[i+1]
				if inDouble && next != '"' && next != '$' && next != escape {
					out.WriteByte(c)
				}
				out.WriteByte(next)
				i++
			}
		case dockerfile && c == '\'' && !inDouble:
			end := strings.IndexByte(text[i+1:], '\'')
			if end < 0 {
				out.WriteString(text[i+1:])
				return out.String()
			}
			out.WriteString(text[i+1 : i+1+end])
			i += end + 1
		case dockerfile && c == '"':
			inDouble = !inDouble
		case c == '$':
			value, consumed := expandReference(text[i:], variables, escape, dockerfile)
			out.WriteString(value)
			i += consumed - 1
		default:
			out.WriteByte(c)
		}
	}
	return out.String()
}

func expandReference(text string, variables map[string]string, escape byte, dockerfile bool) (string, int) {
	rest := text[1:]
	if !dockerfile && strings.HasPrefix(rest, "$") {
		return "$", 2
	}
	if name := variableName.FindString(rest); name != "" {
		if value, ok := variables[name]; ok {
			return value, 1 + len(name)
		}
		return unresolved, 1 + len(name)
	}
	if !strings.HasPrefix(rest, "{") {
		return "$", 1
	}
	depth, end := 0, -1
	for i := 0; i < len(rest) && end < 0; i++ {
		switch rest[i] {
		case '{':
			depth++
		case '}':
			depth--
			if depth == 0 {
				end = i
			}
		}
	}
	if end < 0 {
		return unresolved, len(text)
	}
	consumed := end + 2
	body := rest[1:end]
	name := variableName.FindString(body)
	if name == "" {
		return unresolved, consumed
	}
	body = body[len(name):]
	value, isSet := variables[name]
	if body == "" {
		if isSet {
			return value, consumed
		}
		return unresolved, consumed
	}
	operator := ""
	for _, candidate := range []string{":-", ":+", ":?", "-", "+", "?"} {
		if strings.HasPrefix(body, candidate) {
			operator = candidate
			break
		}
	}
	if operator == "" {
		return unresolved, consumed
	}
	word := body[len(operator):]
	if strings.HasPrefix(operator, ":") {
		isSet = isSet && value != ""
	}
	switch operator[len(operator)-1] {
	case '-':
		if isSet {
			return value, consumed
		}
		return expand(word, variables, escape, dockerfile), consumed
	case '+':
		if isSet {
			return expand(word, variables, escape, dockerfile), consumed
		}
		return "", consumed
	default:
		if isSet {
			return value, consumed
		}
		return unresolved, consumed
	}
}

func appendImage(images []image, ref string) []image {
	if found, ok := normalise(ref); ok {
		return append(images, found)
	}
	return images
}

func splitTag(named string) (string, string, bool) {
	slash := strings.LastIndex(named, "/")
	colon := strings.IndexByte(named[slash+1:], ':')
	if colon < 0 {
		return named, "", false
	}
	return named[:slash+1+colon], named[slash+1+colon+1:], true
}

func normalise(ref string) (image, bool) {
	named, digest, hasDigest := strings.Cut(ref, "@")
	name, tag, hasTag := splitTag(named)
	if name == "" || strings.Contains(name, unresolved) {
		return image{}, false
	}
	tagUnresolved := strings.Contains(tag, unresolved)
	candidate := strings.TrimPrefix(strings.ToLower(name), "registry-1.docker.io/")
	if hasTag && tagUnresolved {
		candidate += ":" + placeholder
	} else if hasTag {
		candidate += ":" + tag
	}
	if hasDigest && !strings.Contains(digest, unresolved) {
		candidate += "@" + digest
	}
	parsed, err := reference.ParseNormalizedNamed(candidate)
	if err != nil {
		return image{}, false
	}
	familiar := reference.FamiliarName(parsed)
	if familiar == "scratch" {
		return image{}, false
	}
	version := "latest"
	if tagged, ok := parsed.(reference.Tagged); ok && !tagUnresolved {
		version = tagged.Tag()
	} else if tagUnresolved || hasDigest {
		version = ""
	}
	return image{familiar, version}, true
}
