FROM dart:3.12.1
WORKDIR /src
COPY pubspec.yaml pubspec.lock ./
RUN dart pub get --enforce-lockfile
COPY bin ./bin
RUN dart compile exe bin/pub_oracle.dart -o /usr/local/bin/pub-oracle && rm -rf /src /root/.pub-cache
