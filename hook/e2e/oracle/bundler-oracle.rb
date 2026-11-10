require "bundler"
require "tmpdir"

PUBLIC_REMOTE = %r{\Ahttps?://(www\.)?rubygems\.org/?\z}i
RUBY_VERSION_LINE = /\Aruby (\d+(?:\.\d+)*)(?:p\d+)?\z/

def public_source?(source)
  return false unless source.instance_of?(Bundler::Source::Rubygems)
  remotes = source.remotes.map(&:to_s)
  remotes.empty? || remotes.any? { |remote| remote.match?(PUBLIC_REMOTE) }
end

def scan(repo, path, records)
  parser = Bundler::LockfileParser.new(File.read(File.join(repo, path)))
  specs = parser.specs.select { |spec| public_source?(spec.source) }
  direct_names = parser.dependencies.keys
  by_name = specs.group_by(&:name)
  seen = {}
  specs.each do |spec|
    identity = "#{spec.name}@#{spec.version}"
    unless seen[identity]
      seen[identity] = true
      direct = direct_names.include?(spec.name) ? "true" : "false"
      records << "node\tpackage\tRubyGems\t#{spec.name}\t#{spec.version}\t#{direct}\t#{path}"
    end
    spec.dependencies.each do |dependency|
      (by_name[dependency.name] || []).each do |target|
        target_identity = "#{target.name}@#{target.version}"
        next if target_identity == identity
        records << "edge\tRubyGems\t#{identity}\t#{target_identity}\t#{path}"
      end
    end
  end
  match = RUBY_VERSION_LINE.match(parser.ruby_version.to_s.strip)
  records << "node\truntime\truntime\truby\t#{match[1]}\t\t#{path}" if match
end

if ARGV.length < 1
  warn "usage: bundler-oracle.rb <repo dir> <Gemfile.lock path>..."
  exit 2
end
repo = ARGV.shift
empty_gemfile = File.join(Dir.mktmpdir, "Gemfile")
File.write(empty_gemfile, "")
ENV["BUNDLE_GEMFILE"] = empty_gemfile
records = []
ARGV.each do |path|
  scan(repo, path, records)
rescue StandardError => error
  warn "bundler oracle: #{path}: #{error.class}: #{error.message}"
end
records.each { |record| puts record }
