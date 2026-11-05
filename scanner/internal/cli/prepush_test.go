package cli

import (
	"reflect"
	"strings"
	"testing"
)

const (
	sha1 = "1111111111111111111111111111111111111111"
	sha2 = "2222222222222222222222222222222222222222"
	zero = "0000000000000000000000000000000000000000"
)

func TestParsePrePush(t *testing.T) {
	cases := []struct {
		name  string
		input string
		want  []Target
	}{
		{"empty", "", nil},
		{"blank lines", "\n\n", nil},
		{"single branch", "refs/heads/main " + sha1 + " refs/heads/main " + zero + "\n",
			[]Target{{Branch: "main", Commit: sha1}}},
		{"branch renamed on remote", "refs/heads/feature/x " + sha1 + " refs/heads/review/x " + sha2 + "\n",
			[]Target{{Branch: "review/x", Commit: sha1}}},
		{"tag skipped", "refs/tags/v1.0 " + sha1 + " refs/tags/v1.0 " + zero + "\n", nil},
		{"delete skipped", "(delete) " + zero + " refs/heads/old " + sha2 + "\n", nil},
		{"delete of branch ref skipped", "refs/heads/old " + zero + " refs/heads/old " + sha2 + "\n", nil},
		{"multiple refs", strings.Join([]string{
			"refs/heads/main " + sha1 + " refs/heads/main " + sha2,
			"refs/tags/v2 " + sha2 + " refs/tags/v2 " + zero,
			"(delete) " + zero + " refs/heads/gone " + sha1,
			"refs/heads/dev " + sha2 + " refs/heads/dev " + zero,
		}, "\n"), []Target{{Branch: "main", Commit: sha1}, {Branch: "dev", Commit: sha2}}},
		{"sha256 zero id", "refs/heads/x " + strings.Repeat("0", 64) + " refs/heads/x " + strings.Repeat("a", 64), nil},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			got, err := ParsePrePush(strings.NewReader(c.input))
			if err != nil {
				t.Fatal(err)
			}
			if !reflect.DeepEqual(got, c.want) {
				t.Errorf("got %+v, want %+v", got, c.want)
			}
		})
	}
}

func TestParsePrePushMalformed(t *testing.T) {
	if _, err := ParsePrePush(strings.NewReader("refs/heads/main " + sha1 + "\n")); err == nil {
		t.Fatal("expected error for malformed line")
	}
}
