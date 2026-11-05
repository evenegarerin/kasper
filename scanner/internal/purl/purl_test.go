package purl

import "testing"

func TestNew(t *testing.T) {
	cases := []struct{ typ, name, version, want string }{
		{"npm", "express", "4.18.2", "pkg:npm/express@4.18.2"},
		{"npm", "@types/node", "20.1.0", "pkg:npm/%40types/node@20.1.0"},
		{"golang", "github.com/google/uuid", "v1.6.0", "pkg:golang/github.com/google/uuid@v1.6.0"},
		{"maven", "org.apache/commons-lang3", "3.14.0", "pkg:maven/org.apache/commons-lang3@3.14.0"},
		{"pypi", "requests", "1.0+local", "pkg:pypi/requests@1.0%2Blocal"},
		{"cargo", "serde", "", "pkg:cargo/serde"},
	}
	for _, c := range cases {
		if got := New(c.typ, c.name, c.version); got != c.want {
			t.Errorf("New(%q, %q, %q) = %q, want %q", c.typ, c.name, c.version, got, c.want)
		}
	}
}
