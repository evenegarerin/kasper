// Package model defines the scan payload (schema/scan-v1.json) and the
// intermediate technology records produced by ecosystem parsers.
package model

// Kinds of technologies.
const (
	KindPackage        = "package"
	KindContainerImage = "container-image"
	KindRuntime        = "runtime"
)

// Ecosystem identifiers.
const (
	EcoNpm     = "npm"
	EcoMaven   = "Maven"
	EcoPyPI    = "PyPI"
	EcoGo      = "Go"
	EcoCrates  = "crates.io"
	EcoDocker  = "docker"
	EcoRuntime = "runtime"
)

// Tech is a technology found by a parser in a single file. DependsOn holds
// indices into the slice returned by the same parser invocation.
type Tech struct {
	Kind      string
	Ecosystem string
	Name      string
	Version   string
	Purl      string
	Direct    *bool
	Source    string
	DependsOn []int
}

// Key identifies a technology for de-duplication.
func (t Tech) Key() string {
	return t.Kind + "\x00" + t.Ecosystem + "\x00" + t.Name + "\x00" + t.Version
}

// Bool returns a pointer to b.
func Bool(b bool) *bool { return &b }

// Payload is the JSON document POSTed to /api/v1/scans.
type Payload struct {
	SchemaVersion int          `json:"schemaVersion"`
	Scanner       Scanner      `json:"scanner"`
	Author        Author       `json:"author"`
	Repository    Repository   `json:"repository"`
	Technologies  []Technology `json:"technologies"`
}

// Scanner describes the scanner build that produced the payload.
type Scanner struct {
	Version string `json:"version"`
	OS      string `json:"os,omitempty"`
	Arch    string `json:"arch,omitempty"`
}

// Author identifies the pusher.
type Author struct {
	Email string `json:"email"`
}

// Repository identifies what was scanned.
type Repository struct {
	RemoteURL string `json:"remoteUrl"`
	Branch    string `json:"branch"`
	Commit    string `json:"commit"`
}

// Technology is a node of the technology graph.
type Technology struct {
	ID        string   `json:"id"`
	Kind      string   `json:"kind"`
	Ecosystem string   `json:"ecosystem"`
	Name      string   `json:"name"`
	Version   string   `json:"version,omitempty"`
	Purl      string   `json:"purl,omitempty"`
	Direct    *bool    `json:"direct,omitempty"`
	Source    string   `json:"source,omitempty"`
	DependsOn []string `json:"dependsOn,omitempty"`
}
