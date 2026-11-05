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
)

replace github.com/google/uuid => ../uuid

exclude golang.org/x/net v0.20.0
