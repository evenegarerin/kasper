// Go oracle for the Kasper hook e2e test.
//
//	go run gomod-oracle.go <repo dir> <go.mod path>...
//
// Parses each go.mod with the go command itself (`go mod edit -json`, the
// pinned golang image's toolchain, offline) and prints what the hook is
// expected to report, as tab-separated records:
//
//	node  runtime  runtime  go  <toolchain version, else go directive>  ""  <manifest>
//	node  package  Go  <module>  <version>  <direct>  <manifest>
//
// Every require is a package; `// indirect` means direct=false. Replace
// directives are applied with Go's rule: a replacement for module@version
// wins over one for the bare module path. A replacement by a local directory
// (no version) keeps the original module path with an empty version, which is
// how the hook documents it.
package main

import (
	"encoding/json"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"regexp"
)

var toolchainVersion = regexp.MustCompile(`^go([0-9]+(\.[0-9]+)*)$`)

type moduleVersion struct {
	Path    string
	Version string
}

type goMod struct {
	Go        string
	Toolchain string
	Require   []struct {
		Path     string
		Version  string
		Indirect bool
	}
	Replace []struct {
		Old moduleVersion
		New moduleVersion
	}
}

func main() {
	if len(os.Args) < 2 {
		fmt.Fprintln(os.Stderr, "usage: gomod-oracle <repo dir> <go.mod path>...")
		os.Exit(2)
	}
	repo := os.Args[1]
	for _, manifest := range os.Args[2:] {
		if err := scan(repo, manifest); err != nil {
			fmt.Fprintf(os.Stderr, "go oracle: %s: %v\n", manifest, err)
			os.Exit(1)
		}
	}
}

func scan(repo, manifest string) error {
	command := exec.Command("go", "mod", "edit", "-json", filepath.Join(repo, manifest))
	command.Stderr = os.Stderr
	output, err := command.Output()
	if err != nil {
		return err
	}
	var mod goMod
	if err := json.Unmarshal(output, &mod); err != nil {
		return err
	}
	if toolchain := toolchainVersion.FindStringSubmatch(mod.Toolchain); toolchain != nil {
		fmt.Printf("node\truntime\truntime\tgo\t%s\t\t%s\n", toolchain[1], manifest)
	} else if mod.Go != "" {
		fmt.Printf("node\truntime\truntime\tgo\t%s\t\t%s\n", mod.Go, manifest)
	}
	byVersion := map[moduleVersion]moduleVersion{}
	byPath := map[string]moduleVersion{}
	for _, replace := range mod.Replace {
		if replace.Old.Version != "" {
			byVersion[replace.Old] = replace.New
		} else {
			byPath[replace.Old.Path] = replace.New
		}
	}
	for _, require := range mod.Require {
		resolved := moduleVersion{require.Path, require.Version}
		replacement, found := byVersion[resolved]
		if !found {
			replacement, found = byPath[require.Path]
		}
		if found {
			if replacement.Version == "" {
				resolved = moduleVersion{require.Path, ""}
			} else {
				resolved = replacement
			}
		}
		fmt.Printf("node\tpackage\tGo\t%s\t%s\t%t\t%s\n", resolved.Path, resolved.Version, !require.Indirect, manifest)
	}
	return nil
}
