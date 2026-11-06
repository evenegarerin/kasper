## Hook script comments

Applies to every hook version, `hook/<version>/script.sh`.

- The script starts with one comment block (after the shebang) that explains what it is and what it does: how it is invoked, that it reads only the pushed commit (not the working tree), which project types it recognises, what it sends where, the token / email / `KASPER_URL` configuration, and that a failure blocks the push.
- No other comments anywhere in the file, including inside embedded awk or sed programs.
- Make the code readable through function and variable names instead of comments.
- Keep the header block accurate whenever the script's behaviour changes.
