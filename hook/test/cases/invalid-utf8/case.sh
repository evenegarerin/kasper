# Bytes that are not valid UTF-8 (in a path, a manifest value and the remote
# URL) become U+FFFD in the JSON; valid multi-byte characters are kept.
# Invalid: lone 0xff, overlong 0xc0 0xaf, a UTF-16 surrogate 0xed 0xa0 0x80,
# a sequence cut short 0xe2 0x82; valid: é and a 4-byte emoji.
prepare_repo() {
  mkdir "$(printf 'svc-\377-caf\303\251')"
  printf '<project><groupId>com.acme</groupId><artifactId>x</artifactId><version>1</version>\n<dependencies><dependency><groupId>org.\300\257bad</groupId><artifactId>a\355\240\200b\342\202</artifactId><version>1.0-\360\237\216\211</version></dependency></dependencies></project>\n' \
    >"$(printf 'svc-\377-caf\303\251')/pom.xml"
}
remote_url=$(printf 'git@github.com:acme/sh\377op.git')
expect_no_stderr=1
