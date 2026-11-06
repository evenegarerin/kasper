// Example module.
module example.com/shop

go 1.22.1

toolchain go1.22.3

require github.com/google/uuid v1.6.0

require (
	github.com/BurntSushi/toml v1.4.0
	golang.org/x/net v0.24.0 // indirect
	"github.com/quoted/mod" v0.0.0-20240101000000-abcdef123456 // some comment; indirect
	gopkg.in/yaml.v3 v3.0.1 // pinned for reasons
	golang.org/x/text v0.14.0 // indirect; kept for tooling
	golang.org/x/sys v0.18.0 // indirectly needed, but not marked indirect
	github.com/pkg/errors v0.9.1
	github.com/acme/forked v1.2.0 // indirect
)

replace github.com/google/uuid => ../uuid

replace gopkg.in/yaml.v3 v3.0.1 => github.com/acme/yaml v3.0.2-fork

replace (
	github.com/pkg/errors v0.8.0 => github.com/acme/errors v0.8.1
	github.com/acme/forked => github.com/acme/forked-v2 v2.0.0
)

exclude golang.org/x/net v0.20.0
