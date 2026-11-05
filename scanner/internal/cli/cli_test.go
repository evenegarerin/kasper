package cli

import (
	"bytes"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"os/exec"
	"path/filepath"
	"strconv"
	"strings"
	"testing"

	"github.com/progeek/kasper/scanner/internal/model"
)

// newRepo creates a git repository with isolated configuration, commits
// files and returns its directory and the commit id.
func newRepo(t *testing.T, files map[string]string) (string, string) {
	t.Helper()
	if _, err := exec.LookPath("git"); err != nil {
		t.Skip("git not installed")
	}
	home := t.TempDir()
	t.Setenv("HOME", home)
	t.Setenv("XDG_CONFIG_HOME", home)
	t.Setenv("GIT_CONFIG_GLOBAL", filepath.Join(home, "gitconfig"))
	t.Setenv("GIT_CONFIG_NOSYSTEM", "1")
	dir := t.TempDir()
	gitCmd(t, dir, "init", "-q", "-b", "main")
	gitCmd(t, dir, "config", "user.name", "Test")
	writeFiles(t, dir, files)
	gitCmd(t, dir, "add", "-A")
	gitCmd(t, dir, "-c", "user.email=committer@example.com", "commit", "-q", "-m", "init")
	return dir, strings.TrimSpace(gitCmd(t, dir, "rev-parse", "HEAD"))
}

func gitCmd(t *testing.T, dir string, args ...string) string {
	t.Helper()
	cmd := exec.Command("git", args...)
	cmd.Dir = dir
	out, err := cmd.CombinedOutput()
	if err != nil {
		t.Fatalf("git %v: %v\n%s", args, err, out)
	}
	return string(out)
}

func writeFiles(t *testing.T, dir string, files map[string]string) {
	t.Helper()
	for p, content := range files {
		full := filepath.Join(dir, filepath.FromSlash(p))
		if err := os.MkdirAll(filepath.Dir(full), 0o755); err != nil {
			t.Fatal(err)
		}
		if err := os.WriteFile(full, []byte(content), 0o644); err != nil {
			t.Fatal(err)
		}
	}
}

type result struct {
	code           int
	stdout, stderr string
}

func runApp(dir string, env map[string]string, stdin string, args ...string) result {
	var out, errb bytes.Buffer
	app := &App{
		Version: "test",
		Dir:     dir,
		Stdin:   strings.NewReader(stdin),
		Stdout:  &out,
		Stderr:  &errb,
		Getenv:  func(k string) string { return env[k] },
	}
	code := app.Run(args)
	return result{code, out.String(), errb.String()}
}

var committed = map[string]string{
	".nvmrc":                      "v18.19.0\n",
	"Dockerfile":                  "FROM node:18-alpine\n",
	"svc/go.mod":                  "module x\n\ngo 1.22\n\nrequire github.com/google/uuid v1.6.0\n",
	"node_modules/dep/Dockerfile": "FROM ignored:1\n",
	"testdata/Dockerfile":         "FROM ignored:2\n",
}

func TestScanDryRunReadsCommittedContentOnly(t *testing.T) {
	dir, sha := newRepo(t, committed)
	gitCmd(t, dir, "config", "user.email", "dev@example.com")
	// Uncommitted modification, a new untracked file and a staged change
	// must all be ignored.
	writeFiles(t, dir, map[string]string{
		".nvmrc":           "v20.0.0\n",
		"Dockerfile":       "FROM python:3.12\n",
		"requirements.txt": "django==5.0\n",
	})
	gitCmd(t, dir, "add", "Dockerfile")

	r := runApp(dir, nil, "", "scan", "--commit", "HEAD", "--branch", "main", "--remote", "git@example.com:acme/shop.git", "--dry-run")
	if r.code != 0 {
		t.Fatalf("exit %d: %s", r.code, r.stderr)
	}
	var p model.Payload
	if err := json.Unmarshal([]byte(r.stdout), &p); err != nil {
		t.Fatalf("invalid JSON: %v\n%s", err, r.stdout)
	}
	if p.SchemaVersion != 1 || p.Author.Email != "dev@example.com" || p.Repository.Commit != sha ||
		p.Repository.Branch != "main" || p.Repository.RemoteURL != "git@example.com:acme/shop.git" || p.Scanner.Version != "test" {
		t.Errorf("unexpected header: %+v", p)
	}
	got := map[string]string{}
	for _, tech := range p.Technologies {
		got[tech.Name] = tech.Version + " " + tech.Source
	}
	want := map[string]string{
		"nodejs":                 "18.19.0 .nvmrc",
		"node":                   "18-alpine Dockerfile",
		"go":                     "1.22 svc/go.mod",
		"github.com/google/uuid": "v1.6.0 svc/go.mod",
	}
	if len(got) != len(want) {
		t.Errorf("technologies = %v, want %v", got, want)
	}
	for k, v := range want {
		if got[k] != v {
			t.Errorf("%s = %q, want %q (all: %v)", k, got[k], v, got)
		}
	}
	validateAgainstSchema(t, []byte(r.stdout))
}

func TestScanOtherCommitWithoutCheckout(t *testing.T) {
	dir, first := newRepo(t, map[string]string{".nvmrc": "16\n"})
	gitCmd(t, dir, "config", "user.email", "dev@example.com")
	writeFiles(t, dir, map[string]string{".nvmrc": "20\n"})
	gitCmd(t, dir, "commit", "-q", "-am", "bump")

	r := runApp(dir, nil, "", "scan", "--commit", first, "--branch", "main", "--remote", "r", "--dry-run")
	if r.code != 0 || !strings.Contains(r.stdout, `"version": "16"`) {
		t.Fatalf("exit %d, stdout %s, stderr %s", r.code, r.stdout, r.stderr)
	}
}

type captured struct {
	headers http.Header
	body    []byte
}

func stubServer(t *testing.T, status int) (*httptest.Server, *[]captured) {
	t.Helper()
	var reqs []captured
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodPost || r.URL.Path != "/api/v1/scans" {
			http.Error(w, "unexpected "+r.Method+" "+r.URL.Path, http.StatusNotFound)
			return
		}
		body, _ := io.ReadAll(r.Body)
		reqs = append(reqs, captured{r.Header.Clone(), body})
		w.WriteHeader(status)
	}))
	t.Cleanup(srv.Close)
	return srv, &reqs
}

func TestPrePushPostsEachBranch(t *testing.T) {
	dir, sha := newRepo(t, committed)
	gitCmd(t, dir, "config", "user.email", "dev@example.com")
	gitCmd(t, dir, "config", "kasper.token", "secret-token")
	srv, reqs := stubServer(t, http.StatusAccepted)

	stdin := "refs/heads/main " + sha + " refs/heads/release " + zero + "\n" +
		"refs/tags/v1 " + sha + " refs/tags/v1 " + zero + "\n" +
		"refs/heads/main " + sha + " refs/heads/main " + zero + "\n"
	r := runApp(dir, map[string]string{"KASPER_URL": srv.URL + "/"}, stdin, "pre-push", "origin", "https://example.com/acme/shop.git")
	if r.code != 0 {
		t.Fatalf("exit %d: %s", r.code, r.stderr)
	}
	if len(*reqs) != 2 {
		t.Fatalf("got %d requests, want 2", len(*reqs))
	}
	for i, branch := range []string{"release", "main"} {
		c := (*reqs)[i]
		if got := c.headers.Get("Authorization"); got != "Bearer secret-token" {
			t.Errorf("Authorization = %q", got)
		}
		if got := c.headers.Get("Content-Type"); got != "application/json" {
			t.Errorf("Content-Type = %q", got)
		}
		if got := c.headers.Get("User-Agent"); got != "kasper-scanner/test" {
			t.Errorf("User-Agent = %q", got)
		}
		var p model.Payload
		if err := json.Unmarshal(c.body, &p); err != nil {
			t.Fatal(err)
		}
		if p.Repository.Branch != branch || p.Repository.Commit != sha || p.Repository.RemoteURL != "https://example.com/acme/shop.git" {
			t.Errorf("request %d repository = %+v", i, p.Repository)
		}
		if len(p.Technologies) != 4 {
			t.Errorf("request %d has %d technologies", i, len(p.Technologies))
		}
		validateAgainstSchema(t, c.body)
	}
}

func TestPrePushTokenFromEnv(t *testing.T) {
	dir, sha := newRepo(t, committed)
	gitCmd(t, dir, "config", "user.email", "dev@example.com")
	srv, reqs := stubServer(t, http.StatusAccepted)
	r := runApp(dir, map[string]string{"KASPER_URL": srv.URL, "KASPER_TOKEN": "env-token"},
		"refs/heads/main "+sha+" refs/heads/main "+zero+"\n", "pre-push", "origin", "u")
	if r.code != 0 || len(*reqs) != 1 || (*reqs)[0].headers.Get("Authorization") != "Bearer env-token" {
		t.Fatalf("exit %d, %d requests, stderr %s", r.code, len(*reqs), r.stderr)
	}
}

func TestPrePushNon2xxFails(t *testing.T) {
	for _, status := range []int{http.StatusBadRequest, http.StatusUnauthorized, http.StatusForbidden, http.StatusRequestEntityTooLarge, http.StatusTooManyRequests, http.StatusInternalServerError} {
		dir, sha := newRepo(t, committed)
		gitCmd(t, dir, "config", "user.email", "dev@example.com")
		gitCmd(t, dir, "config", "kasper.token", "secret-token")
		srv, _ := stubServer(t, status)
		r := runApp(dir, map[string]string{"KASPER_URL": srv.URL}, "refs/heads/main "+sha+" refs/heads/main "+zero+"\n", "pre-push", "origin", "u")
		if r.code == 0 {
			t.Errorf("status %d: exit 0, want non-zero", status)
		}
		if !strings.HasPrefix(r.stderr, "kasper: ") || !strings.Contains(r.stderr, "HTTP "+strconv.Itoa(status)) {
			t.Errorf("status %d: stderr %q", status, r.stderr)
		}
		if strings.Contains(r.stderr, "secret-token") {
			t.Errorf("token leaked in stderr: %q", r.stderr)
		}
	}
}

func TestPrePushUnreachableServerFails(t *testing.T) {
	dir, sha := newRepo(t, committed)
	gitCmd(t, dir, "config", "user.email", "dev@example.com")
	gitCmd(t, dir, "config", "kasper.token", "secret-token")
	srv, _ := stubServer(t, http.StatusAccepted)
	url := srv.URL
	srv.Close()
	r := runApp(dir, map[string]string{"KASPER_URL": url}, "refs/heads/main "+sha+" refs/heads/main "+zero+"\n", "pre-push", "origin", "u")
	if r.code == 0 || !strings.HasPrefix(r.stderr, "kasper: could not reach") {
		t.Fatalf("exit %d, stderr %q", r.code, r.stderr)
	}
}

func TestPrePushMissingIdentityFails(t *testing.T) {
	dir, sha := newRepo(t, committed)
	push := "refs/heads/main " + sha + " refs/heads/main " + zero + "\n"

	r := runApp(dir, nil, push, "pre-push", "origin", "u")
	if r.code == 0 || !strings.Contains(r.stderr, "user.email") {
		t.Errorf("missing email: exit %d, stderr %q", r.code, r.stderr)
	}

	gitCmd(t, dir, "config", "user.email", "dev@example.com")
	r = runApp(dir, nil, push, "pre-push", "origin", "u")
	if r.code == 0 || !strings.Contains(r.stderr, "git config --global kasper.token") {
		t.Errorf("missing token: exit %d, stderr %q", r.code, r.stderr)
	}
}

func TestPrePushNothingToScan(t *testing.T) {
	// No git repo, no identity: still succeeds because nothing is pushed.
	for _, stdin := range []string{"", "refs/tags/v1 " + sha1 + " refs/tags/v1 " + zero + "\n"} {
		r := runApp(t.TempDir(), nil, stdin, "pre-push", "origin", "u")
		if r.code != 0 {
			t.Errorf("stdin %q: exit %d, stderr %q", stdin, r.code, r.stderr)
		}
	}
}

func TestUsageErrors(t *testing.T) {
	for _, args := range [][]string{nil, {"bogus"}, {"pre-push", "origin"}, {"scan", "--dry-run"}} {
		if r := runApp(t.TempDir(), nil, "", args...); r.code != 2 {
			t.Errorf("%v: exit %d, want 2", args, r.code)
		}
	}
	if r := runApp("", nil, "", "version"); r.code != 0 || !strings.HasPrefix(r.stdout, "kasper-scanner test") {
		t.Errorf("version: %+v", r)
	}
}
