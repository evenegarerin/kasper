// Package cli implements the kasper-scanner command line.
package cli

import (
	"bufio"
	"context"
	"encoding/json"
	"errors"
	"flag"
	"fmt"
	"io"
	"net/http"
	"runtime"
	"strings"

	"github.com/progeek/kasper/scanner/internal/gitsrc"
	"github.com/progeek/kasper/scanner/internal/model"
	"github.com/progeek/kasper/scanner/internal/scan"
	"github.com/progeek/kasper/scanner/internal/upload"
)

// DefaultURL is the Kasper server used when KASPER_URL is unset.
const DefaultURL = "https://kasper.progeek.de"

// App holds the process environment so the CLI can be tested in-process.
type App struct {
	Version    string
	Dir        string // git working directory; "" = current directory
	Stdin      io.Reader
	Stdout     io.Writer
	Stderr     io.Writer
	Getenv     func(string) string
	HTTPClient *http.Client
}

// usageError marks errors that should print usage and exit 2.
type usageError struct{ msg string }

func (e usageError) Error() string { return e.msg }

const usage = `usage:
  kasper-scanner pre-push <remote-name> <remote-url>   (reads git pre-push stdin)
  kasper-scanner scan [--commit <sha|HEAD>] --branch <name> --remote <url> [--dry-run]
  kasper-scanner version`

// Run executes the command line and returns the process exit code.
func (a *App) Run(args []string) int {
	err := a.run(args)
	if err == nil {
		return 0
	}
	fmt.Fprintf(a.Stderr, "kasper: %v\n", err)
	var ue usageError
	if errors.As(err, &ue) {
		fmt.Fprintln(a.Stderr, usage)
		return 2
	}
	return 1
}

func (a *App) run(args []string) error {
	if len(args) == 0 {
		return usageError{"missing command"}
	}
	switch args[0] {
	case "version", "--version", "-v":
		fmt.Fprintf(a.Stdout, "kasper-scanner %s (%s/%s)\n", a.Version, runtime.GOOS, runtime.GOARCH)
		return nil
	case "pre-push":
		return a.prePush(args[1:])
	case "scan":
		return a.scan(args[1:])
	case "help", "-h", "--help":
		fmt.Fprintln(a.Stdout, usage)
		return nil
	default:
		return usageError{fmt.Sprintf("unknown command %q", args[0])}
	}
}

// Target is one branch update to scan.
type Target struct {
	Branch string
	Commit string
}

const zeroSHA1 = "0000000000000000000000000000000000000000"

// ParsePrePush parses git's pre-push stdin
// ("<local ref> <local sha> <remote ref> <remote sha>" per line) and returns
// the branch updates to scan. Tags, other refs and deletions are skipped.
func ParsePrePush(r io.Reader) ([]Target, error) {
	var targets []Target
	sc := bufio.NewScanner(r)
	sc.Buffer(make([]byte, 64<<10), 1<<20)
	for sc.Scan() {
		line := strings.TrimSpace(sc.Text())
		if line == "" {
			continue
		}
		f := strings.Fields(line)
		if len(f) != 4 {
			return nil, fmt.Errorf("unexpected pre-push input line %q", line)
		}
		localRef, localSHA, remoteRef := f[0], f[1], f[2]
		if !strings.HasPrefix(localRef, "refs/heads/") || isZero(localSHA) {
			continue
		}
		targets = append(targets, Target{
			Branch: strings.TrimPrefix(remoteRef, "refs/heads/"),
			Commit: localSHA,
		})
	}
	if err := sc.Err(); err != nil {
		return nil, fmt.Errorf("reading pre-push input: %v", err)
	}
	return targets, nil
}

func isZero(sha string) bool {
	return strings.Trim(sha, "0") == "" // SHA-1 or SHA-256 all-zero ids
}

func (a *App) prePush(args []string) error {
	if len(args) != 2 {
		return usageError{"pre-push needs <remote-name> <remote-url>"}
	}
	remoteURL := args[1]
	targets, err := ParsePrePush(a.Stdin)
	if err != nil {
		return err
	}
	if len(targets) == 0 {
		return nil
	}
	repo := gitsrc.Repo{Dir: a.Dir}
	id, err := a.identity(repo, true)
	if err != nil {
		return err
	}
	for _, t := range targets {
		p, err := a.buildPayload(repo, id.email, remoteURL, t.Branch, t.Commit)
		if err != nil {
			return err
		}
		if err := a.send(id, p); err != nil {
			return err
		}
	}
	return nil
}

func (a *App) scan(args []string) error {
	fs := flag.NewFlagSet("scan", flag.ContinueOnError)
	fs.SetOutput(io.Discard)
	commit := fs.String("commit", "HEAD", "commit to scan")
	branch := fs.String("branch", "", "branch name")
	remote := fs.String("remote", "", "remote URL")
	dryRun := fs.Bool("dry-run", false, "print the payload instead of sending it")
	if err := fs.Parse(args); err != nil {
		return usageError{err.Error()}
	}
	if fs.NArg() > 0 {
		return usageError{fmt.Sprintf("unexpected argument %q", fs.Arg(0))}
	}
	if *branch == "" || *remote == "" {
		return usageError{"scan needs --branch and --remote"}
	}
	repo := gitsrc.Repo{Dir: a.Dir}
	id, err := a.identity(repo, !*dryRun)
	if err != nil {
		return err
	}
	sha, err := repo.ResolveCommit(*commit)
	if err != nil {
		return err
	}
	p, err := a.buildPayload(repo, id.email, *remote, *branch, sha)
	if err != nil {
		return err
	}
	if *dryRun {
		enc := json.NewEncoder(a.Stdout)
		enc.SetIndent("", "  ")
		return enc.Encode(p)
	}
	return a.send(id, p)
}

type identity struct {
	email, token, url string
}

func (a *App) identity(repo gitsrc.Repo, needToken bool) (identity, error) {
	var id identity
	email, err := repo.Config("user.email")
	if err != nil {
		return id, err
	}
	if email == "" {
		return id, errors.New("git user.email is not set; run: git config --global user.email you@example.com")
	}
	id.email = email
	id.url = a.Getenv("KASPER_URL")
	if id.url == "" {
		id.url = DefaultURL
	}
	if !needToken {
		return id, nil
	}
	token, err := repo.Config("kasper.token")
	if err != nil {
		return id, err
	}
	if token == "" {
		token = strings.TrimSpace(a.Getenv("KASPER_TOKEN"))
	}
	if token == "" {
		return id, errors.New("no Kasper token configured; run: git config --global kasper.token <token>  (or set KASPER_TOKEN)")
	}
	id.token = token
	return id, nil
}

func (a *App) buildPayload(repo gitsrc.Repo, email, remoteURL, branch, commit string) (*model.Payload, error) {
	techs, err := scan.Commit(repo, commit, func(msg string) {
		fmt.Fprintf(a.Stderr, "kasper: warning: %s\n", msg)
	})
	if err != nil {
		return nil, err
	}
	if techs == nil {
		techs = []model.Technology{}
	}
	return &model.Payload{
		SchemaVersion: 1,
		Scanner:       model.Scanner{Version: a.Version, OS: runtime.GOOS, Arch: runtime.GOARCH},
		Author:        model.Author{Email: email},
		Repository:    model.Repository{RemoteURL: remoteURL, Branch: branch, Commit: commit},
		Technologies:  techs,
	}, nil
}

func (a *App) send(id identity, p *model.Payload) error {
	body, err := json.Marshal(p)
	if err != nil {
		return err
	}
	client := a.HTTPClient
	if client == nil {
		client = &http.Client{Timeout: upload.Timeout}
	}
	return upload.Post(context.Background(), client, id.url, id.token, "kasper-scanner/"+a.Version, body)
}
