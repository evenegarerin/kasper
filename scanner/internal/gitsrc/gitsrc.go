// Package gitsrc reads repository content at a specific commit through the
// git CLI, so uncommitted changes are ignored and any commit can be scanned
// without checking it out.
package gitsrc

import (
	"bytes"
	"errors"
	"fmt"
	"os/exec"
	"strconv"
	"strings"
)

// Repo runs git in Dir ("" means the current directory).
type Repo struct {
	Dir string
}

// File is a blob entry of a commit's tree.
type File struct {
	Path string
	OID  string
	Size int64
}

func (r Repo) run(args ...string) ([]byte, error) {
	cmd := exec.Command("git", args...)
	cmd.Dir = r.Dir
	var stdout, stderr bytes.Buffer
	cmd.Stdout = &stdout
	cmd.Stderr = &stderr
	cmd.Stdin = nil // never consume the hook's stdin
	if err := cmd.Run(); err != nil {
		msg := strings.TrimSpace(stderr.String())
		if msg == "" {
			msg = err.Error()
		}
		return stdout.Bytes(), &Error{Args: args, Msg: msg, Err: err}
	}
	return stdout.Bytes(), nil
}

// Error is a failed git invocation.
type Error struct {
	Args []string
	Msg  string
	Err  error
}

func (e *Error) Error() string {
	return fmt.Sprintf("git %s: %s", strings.Join(e.Args, " "), e.Msg)
}

func (e *Error) Unwrap() error { return e.Err }

// ResolveCommit resolves a revision (sha, HEAD, branch) to a full commit id.
func (r Repo) ResolveCommit(rev string) (string, error) {
	out, err := r.run("rev-parse", "--verify", "--quiet", "--end-of-options", rev+"^{commit}")
	if err != nil {
		return "", fmt.Errorf("cannot resolve commit %q", rev)
	}
	return strings.TrimSpace(string(out)), nil
}

// ListFiles lists all blobs in the commit's tree. Submodules and symlinks
// are omitted.
func (r Repo) ListFiles(commit string) ([]File, error) {
	out, err := r.run("ls-tree", "-r", "-z", "-l", "--full-tree", commit)
	if err != nil {
		return nil, err
	}
	var files []File
	for _, rec := range bytes.Split(out, []byte{0}) {
		if len(rec) == 0 {
			continue
		}
		meta, path, ok := strings.Cut(string(rec), "\t")
		if !ok {
			return nil, fmt.Errorf("unexpected ls-tree output %q", rec)
		}
		f := strings.Fields(meta) // mode type oid size
		if len(f) != 4 || f[1] != "blob" || f[0] == "120000" {
			continue
		}
		size, err := strconv.ParseInt(f[3], 10, 64)
		if err != nil {
			return nil, fmt.Errorf("unexpected ls-tree size %q", f[3])
		}
		files = append(files, File{Path: path, OID: f[2], Size: size})
	}
	return files, nil
}

// ReadBlob returns the content of a blob object.
func (r Repo) ReadBlob(oid string) ([]byte, error) {
	return r.run("cat-file", "blob", oid)
}

// Config returns a git config value, or "" if it is not set.
func (r Repo) Config(key string) (string, error) {
	out, err := r.run("config", "--get", key)
	if err != nil {
		var ee *exec.ExitError
		if errors.As(err, &ee) && ee.ExitCode() == 1 {
			return "", nil // key not set
		}
		return "", err
	}
	return strings.TrimSpace(string(out)), nil
}
