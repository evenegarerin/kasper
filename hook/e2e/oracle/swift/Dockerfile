FROM swift:6.4.2-noble
WORKDIR /src
COPY swift-oracle.swift ./
RUN swiftc -O -o /usr/local/bin/swift-oracle swift-oracle.swift && rm -rf /src
