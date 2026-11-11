require_relative "lib/foo/version"
Gem::Specification.new do |spec|
  spec.name = "foo"
  spec.add_dependency "rack", ">= 2.0", "< 4"
  spec.add_runtime_dependency("json", "2.7.1")
  spec.add_development_dependency 'rake', '= 13.1.0'
  s.add_runtime_dependency(%q<thor>.freeze, ["~> 1.0"])
  s.add_dependency(%q<zeitwerk>.freeze, ["= 2.6.12"])
  spec.add_dependency name_var, "1.0"
end
