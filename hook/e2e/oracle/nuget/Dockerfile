FROM mcr.microsoft.com/dotnet/sdk:10.0.100-alpine3.22
ENV DOTNET_CLI_TELEMETRY_OPTOUT=1 DOTNET_NOLOGO=1 DOTNET_SKIP_FIRST_TIME_EXPERIENCE=1
WORKDIR /src
COPY NugetOracle.csproj Program.cs ./
RUN dotnet publish -c Release -o /oracle-bin --nologo -v quiet && rm -rf /src /root/.nuget
ENV MSBUILD_EXE_PATH=/usr/share/dotnet/sdk/10.0.100/MSBuild.dll \
    MSBuildExtensionsPath=/usr/share/dotnet/sdk/10.0.100/ \
    MSBuildSDKsPath=/usr/share/dotnet/sdk/10.0.100/Sdks \
    KASPER_SDK_DIRECTORY=/usr/share/dotnet/sdk/10.0.100/ \
    DOTNET_CLI_HOME=/tmp NUGET_PACKAGES=/tmp/nuget-packages MSBUILDDISABLENUGETSDKRESOLVER=1
ENTRYPOINT ["dotnet", "/oracle-bin/NugetOracle.dll"]
