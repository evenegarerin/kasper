// Command kasper-scanner builds a technology graph of a pushed commit and
// sends it to the Kasper backend. It is run by the Kasper pre-push loader.
package main

import (
	"os"

	"github.com/progeek/kasper/scanner/internal/cli"
)

// version is set at build time with -ldflags "-X main.version=...".
var version = "dev"

func main() {
	app := &cli.App{
		Version: version,
		Stdin:   os.Stdin,
		Stdout:  os.Stdout,
		Stderr:  os.Stderr,
		Getenv:  os.Getenv,
	}
	os.Exit(app.Run(os.Args[1:]))
}
