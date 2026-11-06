# Control characters from the repository (here an ESC sequence inside a
# broken pom) are removed from warnings; the harness rejects any ESC on stderr.
prepare_repo() {
  printf '<project><groupId>a</groupId><artifactId>b</artifactId><version>1</vers\033[31mion></project>\n' >pom.xml
}
expect_uploads=1
expect_stderr="kasper: warning: skipping pom.xml (maven parser): XML syntax error: unexpected end element </vers[31mion>"
