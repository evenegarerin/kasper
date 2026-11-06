# Strings full of commas (the tokenizer reads comma-separated chunks) with
# escaped quotes and backslashes next to the chunk borders; 100,000 commas
# must not make the tokenizer quadratic.
prepare_repo() {
  awk 'BEGIN {
    printf "{\n  \"name\": \"shop\",\n  \"lockfileVersion\": 3,\n  \"packages\": {\n"
    printf "    \"\": { \"name\": \"shop\", \"dependencies\": { \"left-pad\": \"^1.3.0\" }, \"description\": \""
    for (i = 0; i < 100000; i++) printf ","
    printf "\\\\\\\\,\\\\\\\",\\\\\\\\\\\\\\\",}\" },\n"
    printf "    \"node_modules/left-pad\": { \"version\": \"1.3.0\", \"description\": \"a,\\\\\\\",b\\\\\\\\\", \"license\": \"WTFPL\" }\n"
    printf "  }\n}\n"
  }' >package-lock.json
}
expect_no_stderr=1
