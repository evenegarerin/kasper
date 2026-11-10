# Build output directories (bin/, obj/) are not scanned for .NET files; they
# are generated because they would be easy to commit by mistake.
prepare_repo() {
  mkdir -p src/App/obj src/App/bin/Release
  printf '{"version": 1, "dependencies": {"net8.0": {"Leak.Obj": {"type": "Direct", "resolved": "1.0.0"}}}}\n' >src/App/obj/packages.lock.json
  printf '<Project><ItemGroup><PackageReference Include="Leak.Bin" Version="1.0.0" /></ItemGroup></Project>\n' >src/App/bin/Release/Copy.csproj
}
expect_stderr="kasper: warning: skipping broken/Broken.csproj (nuget parser): XML syntax error: unexpected end element </Item>
kasper: warning: skipping brokenlock/packages.lock.json (nuget parser): unsupported packages.lock.json version 3"
