require "bundler"
require "prism"

PUBLIC_REMOTE = %r{\Ahttps?://(www\.)?rubygems\.org/?\z}i
GEMSPEC_METHODS = %i[add_dependency add_runtime_dependency add_development_dependency].freeze

$records = []

def oracle_warn(path, message)
  warn "gem manifest oracle: #{path}: #{message}"
end

def exact_version(requirements)
  return "" unless requirements.size == 1
  operator, version = Gem::Requirement.parse(requirements.first)
  operator == "=" ? version.to_s : ""
rescue Gem::Requirement::BadRequirementError, ArgumentError
  ""
end

def gem_record(name, version, path)
  $records << "node\tpackage\tRubyGems\t#{name}\t#{version}\ttrue\t#{path}"
end

class OracleDsl < Bundler::Dsl
  attr_reader :declared_ruby

  def eval_gemfile(gemfile, contents = nil)
    return if @evaluating
    @evaluating = true
    super
  end

  def gemspec(*)
  end

  def ruby(*versions)
    options = versions.last.is_a?(Hash) ? versions.pop : {}
    return if options.key?(:file) || options.key?("file")
    engine = options[:engine] || options["engine"]
    return if engine && engine.to_s != "ruby"
    return unless versions.all?(String)
    @declared_ruby = exact_version(versions)
  end

  def global_remotes
    @sources.global_rubygems_source.remotes.map(&:to_s)
  end
end

def public_rubygems_source?(source, global_remotes)
  return global_remotes.empty? || global_remotes.any? { |remote| remote.match?(PUBLIC_REMOTE) } if source.nil?
  return false unless source.is_a?(Bundler::Source::Rubygems)
  remotes = source.remotes.map(&:to_s)
  return global_remotes.empty? || global_remotes.any? { |remote| remote.match?(PUBLIC_REMOTE) } if remotes.empty?
  remotes.any? { |remote| remote.match?(PUBLIC_REMOTE) }
end

def scan_gemfile(repo, path)
  file = File.join(repo, path)
  ENV["BUNDLE_GEMFILE"] = file
  Bundler.reset!
  dsl = OracleDsl.new
  Dir.chdir(File.dirname(file)) { dsl.eval_gemfile(file) }
  global_remotes = dsl.global_remotes
  dsl.dependencies.each do |dependency|
    source = dependency.instance_variable_get(:@source) || dependency.source
    next unless public_rubygems_source?(source, global_remotes)
    requirements = dependency.requirement.requirements
    version = requirements.size == 1 && requirements.first.first == "=" && dependency.requirement.to_s != ">= 0" ? requirements.first.last.to_s : ""
    gem_record(dependency.name, version, path)
  end
  ruby = dsl.declared_ruby
  $records << "node\truntime\truntime\truby\t#{ruby}\t\t#{path}" if ruby && ruby.match?(/\A[0-9]+(\.[0-9]+)*\z/)
rescue StandardError, ScriptError => error
  oracle_warn(path, "#{error.class}: #{error.message.strip.lines.grep(/\S/).first(3).map(&:strip).join(" | ")}")
end

def literal_string(node)
  return node.unescaped if node.is_a?(Prism::StringNode)
  if node.is_a?(Prism::CallNode) && node.name == :freeze && node.arguments.nil? && node.receiver.is_a?(Prism::StringNode)
    return node.receiver.unescaped
  end
  nil
end

def literal_requirements(nodes)
  nodes.flat_map do |node|
    if node.is_a?(Prism::ArrayNode)
      values = node.elements.map { |element| literal_string(element) }
      return nil if values.include?(nil)
      values
    else
      value = literal_string(node)
      return nil if value.nil?
      [value]
    end
  end
end

def each_call(node, &block)
  return if node.nil?
  yield node if node.is_a?(Prism::CallNode)
  node.compact_child_nodes.each { |child| each_call(child, &block) }
end

def scan_gemspec(repo, path)
  result = Prism.parse_file(File.join(repo, path))
  return oracle_warn(path, result.errors.first.message) unless result.errors.empty?
  each_call(result.value) do |call|
    next unless GEMSPEC_METHODS.include?(call.name) && call.receiver
    arguments = call.arguments&.arguments || []
    name = arguments.first && literal_string(arguments.first)
    next unless name&.match?(/\A[A-Za-z0-9._-]+\z/)
    requirements = literal_requirements(arguments.drop(1).reject { |argument| argument.is_a?(Prism::KeywordHashNode) })
    gem_record(name, requirements ? exact_version(requirements) : "", path)
  end
end

repo, *paths = ARGV
paths.each do |path|
  if path.end_with?(".gemspec")
    scan_gemspec(repo, path)
  else
    scan_gemfile(repo, path)
  end
end
$stdout.write($records.map { |record| "#{record}\n" }.join)
