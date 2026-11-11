using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Runtime.CompilerServices;
using System.Runtime.Loader;
using System.Text.Json;
using System.Text.RegularExpressions;
using System.Xml.Linq;
using Microsoft.Build.Evaluation;
using NuGet.Frameworks;
using NuGet.LibraryModel;
using NuGet.Packaging;
using NuGet.ProjectModel;
using NuGet.Versioning;

public static class Program
{
    public static int Main(string[] args)
    {
        var sdkDirectory = Environment.GetEnvironmentVariable("KASPER_SDK_DIRECTORY");
        AssemblyLoadContext.Default.Resolving += (context, name) =>
        {
            var candidate = Path.Combine(sdkDirectory, name.Name + ".dll");
            return File.Exists(candidate) ? context.LoadFromAssemblyPath(candidate) : null;
        };
        return NugetOracle.Run(args);
    }
}

public static class NugetOracle
{
    static readonly Regex LockfileName = new Regex(@"^packages(\..+)?\.lock\.json$");
    static readonly Regex ProjectName = new Regex(@".\.(csproj|fsproj|vbproj)$");
    static readonly Regex NumericVersion = new Regex(@"^[0-9]+(\.[0-9]+)*$");
    static readonly Regex CoreFramework = new Regex(@"^netcoreapp([0-9]+\.[0-9]+)$");
    static readonly Regex ModernFramework = new Regex(@"^net([0-9]+)\.([0-9]+)$");
    static readonly HashSet<string> ReleasedFrameworkVersions = new HashSet<string> {
        "1.0", "1.1", "2.0", "3.0", "3.5", "4.0", "4.5", "4.5.1", "4.5.2", "4.6", "4.6.1", "4.6.2", "4.7", "4.7.1", "4.7.2", "4.8", "4.8.1"
    };

    static string repository;
    static readonly List<string> Records = new List<string>();

    [MethodImpl(MethodImplOptions.NoInlining)]
    public static int Run(string[] args)
    {
        if (args.Length < 1)
        {
            Console.Error.WriteLine("usage: NugetOracle <repo dir> <path>...");
            return 2;
        }
        repository = Path.GetFullPath(args[0]).TrimEnd('/');
        var paths = args.Skip(1).ToList();
        var lockfileDirectories = new HashSet<string>(paths.Where(path => LockfileName.IsMatch(Path.GetFileName(path))).Select(DirectoryOf));
        foreach (var path in paths)
        {
            var name = Path.GetFileName(path);
            try
            {
                if (LockfileName.IsMatch(name)) ScanLockfile(path);
                else if (name == "global.json") ScanGlobalJson(path);
                else if (name == "packages.config")
                {
                    if (!lockfileDirectories.Contains(DirectoryOf(path))) ScanPackagesConfig(path);
                }
                else if (ProjectName.IsMatch(name)) ScanProject(path, !lockfileDirectories.Contains(DirectoryOf(path)));
            }
            catch (Exception error)
            {
                Console.Error.WriteLine($"nuget oracle: {path}: {error.GetType().Name}: {error.Message}");
            }
        }
        foreach (var record in Records) Console.Out.Write(record + "\n");
        return 0;
    }

    static string DirectoryOf(string path)
    {
        var slash = path.LastIndexOf('/');
        return slash < 0 ? "" : path.Substring(0, slash + 1);
    }

    static string FullPath(string path) => Path.Combine(repository, path);

    static string VersionText(NuGetVersion version) => version.OriginalVersion ?? version.ToNormalizedString();

    static void AddPackage(string id, string version, string direct, string source) =>
        Records.Add($"node\tpackage\tNuGet\t{id}\t{version}\t{direct}\t{source}");

    static void AddRuntime(string version, string source) => AddRuntime("dotnet", version, source);

    static void AddRuntime(string product, string version, string source) =>
        Records.Add($"node\truntime\truntime\t{product}\t{version}\t\t{source}");

    static void ScanLockfile(string path)
    {
        var lockfile = PackagesLockFileFormat.Read(FullPath(path));
        if (lockfile.Version != 1 && lockfile.Version != 2) throw new InvalidDataException($"unsupported packages.lock.json version {lockfile.Version}");
        var direct = new HashSet<string>();
        foreach (var target in lockfile.Targets)
        {
            foreach (var dependency in target.Dependencies)
            {
                if (dependency.Type == PackageDependencyType.Direct && dependency.ResolvedVersion != null) direct.Add(dependency.Id + "@" + VersionText(dependency.ResolvedVersion));
            }
        }
        var seen = new HashSet<string>();
        foreach (var target in lockfile.Targets)
        {
            var byId = new Dictionary<string, LockFileDependency>(StringComparer.OrdinalIgnoreCase);
            foreach (var dependency in target.Dependencies) byId.TryAdd(dependency.Id, dependency);
            foreach (var dependency in target.Dependencies)
            {
                if (dependency.Type == PackageDependencyType.Project || dependency.ResolvedVersion == null) continue;
                var identity = dependency.Id + "@" + VersionText(dependency.ResolvedVersion);
                if (seen.Add(identity)) AddPackage(dependency.Id, VersionText(dependency.ResolvedVersion), direct.Contains(identity) ? "true" : "false", path);
                foreach (var child in dependency.Dependencies)
                {
                    if (!byId.TryGetValue(child.Id, out var childDependency)) continue;
                    if (childDependency.Type == PackageDependencyType.Project || childDependency.ResolvedVersion == null) continue;
                    var childIdentity = childDependency.Id + "@" + VersionText(childDependency.ResolvedVersion);
                    if (childIdentity != identity) Records.Add($"edge\tNuGet\t{identity}\t{childIdentity}\t{path}");
                }
            }
        }
    }

    static void ScanGlobalJson(string path)
    {
        var options = new JsonDocumentOptions { CommentHandling = JsonCommentHandling.Skip, AllowTrailingCommas = true };
        using var document = JsonDocument.Parse(File.ReadAllText(FullPath(path)), options);
        if (document.RootElement.ValueKind != JsonValueKind.Object) throw new InvalidDataException("the document is not an object");
        if (!document.RootElement.TryGetProperty("sdk", out var sdk) || sdk.ValueKind != JsonValueKind.Object) return;
        if (!sdk.TryGetProperty("version", out var version) || version.ValueKind != JsonValueKind.String) return;
        var text = version.GetString().Trim();
        if (text.StartsWith("v")) text = text.Substring(1);
        if (NumericVersion.IsMatch(text)) AddRuntime(text, path);
    }

    static void ScanPackagesConfig(string path)
    {
        var reader = new PackagesConfigReader(XDocument.Load(FullPath(path)));
        foreach (var package in reader.GetPackages(true))
        {
            var version = package.PackageIdentity.Version;
            AddPackage(package.PackageIdentity.Id, version == null ? "" : ExactVersion(VersionText(version)), "true", path);
        }
    }

    static string ExactVersion(string text)
    {
        text = (text ?? "").Trim();
        if (text.Length == 0 || !VersionRange.TryParse(text, out var range) || range.IsFloating) return "";
        if (text.StartsWith("["))
        {
            if (range.HasLowerAndUpperBounds && range.IsMinInclusive && range.IsMaxInclusive && range.MinVersion.Equals(range.MaxVersion)) return text.Substring(1, text.Length - 2).Trim();
            return "";
        }
        if (text.StartsWith("(")) return "";
        return NuGetVersion.TryParse(text, out _) ? text : "";
    }

    static string RuntimeVersion(string framework)
    {
        framework = framework.Trim().ToLowerInvariant();
        var dash = framework.IndexOf('-');
        if (dash >= 0) framework = framework.Substring(0, dash);
        var core = CoreFramework.Match(framework);
        if (core.Success) return core.Groups[1].Value;
        var modern = ModernFramework.Match(framework);
        if (modern.Success && int.Parse(modern.Groups[1].Value) >= 5) return modern.Groups[1].Value + "." + modern.Groups[2].Value;
        return "";
    }

    static string ReleasedFrameworkVersion(Version version)
    {
        var text = version.Major + "." + version.Minor + (version.Build > 0 ? "." + version.Build : "");
        return ReleasedFrameworkVersions.Contains(text) ? text : "";
    }

    static string FrameworkRuntimeVersion(string framework)
    {
        framework = framework.Trim();
        var dash = framework.IndexOf('-');
        if (dash >= 0) framework = framework.Substring(0, dash);
        var parsed = NuGetFramework.Parse(framework);
        if (parsed.Framework != FrameworkConstants.FrameworkIdentifiers.Net) return "";
        return ReleasedFrameworkVersion(parsed.Version);
    }

    static string TargetFrameworkVersionRuntime(Project project)
    {
        var identifier = project.GetPropertyValue("TargetFrameworkIdentifier").Trim();
        if (identifier.Length > 0 && !string.Equals(identifier, ".NETFramework", StringComparison.OrdinalIgnoreCase)) return "";
        var property = project.GetProperty("TargetFrameworkVersion");
        var file = property?.Xml?.ContainingProject?.FullPath;
        if (file == null || !file.StartsWith(repository + "/")) return "";
        var text = property.EvaluatedValue.Trim();
        if (text.StartsWith("v") || text.StartsWith("V")) text = text.Substring(1);
        return Version.TryParse(text, out var version) ? ReleasedFrameworkVersion(version) : "";
    }

    static IEnumerable<string> FrameworkList(string text) =>
        text.Split(';').Select(framework => framework.Trim()).Where(framework => framework.Length > 0).Distinct();

    static void ScanProject(string path, bool packagesWanted)
    {
        using var collection = new ProjectCollection();
        var settings = ProjectLoadSettings.IgnoreMissingImports | ProjectLoadSettings.IgnoreInvalidImports | ProjectLoadSettings.IgnoreEmptyImports;
        var outer = new Project(FullPath(path), new Dictionary<string, string>(), null, collection, settings);
        var frameworkText = outer.GetPropertyValue("TargetFrameworks");
        if (frameworkText.Trim().Length == 0) frameworkText = outer.GetPropertyValue("TargetFramework");
        foreach (var framework in FrameworkList(frameworkText))
        {
            var runtime = RuntimeVersion(framework);
            if (runtime != "") AddRuntime(runtime, path);
            else if (FrameworkRuntimeVersion(framework) != "") AddRuntime("dotnetfx", FrameworkRuntimeVersion(framework), path);
        }
        if (frameworkText.Trim().Length == 0)
        {
            var frameworkVersion = TargetFrameworkVersionRuntime(outer);
            if (frameworkVersion != "") AddRuntime("dotnetfx", frameworkVersion, path);
        }
        if (!packagesWanted) return;
        var innerFrameworks = FrameworkList(outer.GetPropertyValue("TargetFrameworks")).ToList();
        if (innerFrameworks.Count == 0)
        {
            ReportPackages(outer);
            return;
        }
        foreach (var framework in innerFrameworks)
        {
            var globals = new Dictionary<string, string> { ["TargetFramework"] = framework };
            ReportPackages(new Project(FullPath(path), globals, null, collection, settings));
        }
    }

    static string RepositoryPathOf(ProjectItem item)
    {
        var file = item.Xml?.ContainingProject?.FullPath;
        if (file == null || !file.StartsWith(repository + "/")) return null;
        return file.Substring(repository.Length + 1);
    }

    static void ReportPackages(Project project)
    {
        var central = string.Equals(project.GetPropertyValue("ManagePackageVersionsCentrally").Trim(), "true", StringComparison.OrdinalIgnoreCase);
        var centralVersions = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
        if (central)
        {
            foreach (var item in project.GetItems("PackageVersion"))
            {
                if (RepositoryPathOf(item) != null) centralVersions[item.EvaluatedInclude] = item.GetMetadataValue("Version");
            }
        }
        foreach (var item in project.GetItems("PackageReference"))
        {
            var source = RepositoryPathOf(item);
            if (source == null || string.Equals(item.GetMetadataValue("IsImplicitlyDefined"), "true", StringComparison.OrdinalIgnoreCase)) continue;
            var version = item.GetMetadataValue("Version");
            if (central)
            {
                var versionOverride = item.GetMetadataValue("VersionOverride");
                if (versionOverride.Trim().Length > 0) version = versionOverride;
                else if (version.Trim().Length == 0 && centralVersions.TryGetValue(item.EvaluatedInclude, out var centralVersion)) version = centralVersion;
            }
            AddPackage(item.EvaluatedInclude, ExactVersion(version), "true", source);
        }
        if (!central) return;
        foreach (var item in project.GetItems("GlobalPackageReference"))
        {
            var source = RepositoryPathOf(item);
            if (source != null) AddPackage(item.EvaluatedInclude, ExactVersion(item.GetMetadataValue("Version")), "true", source);
        }
    }
}
