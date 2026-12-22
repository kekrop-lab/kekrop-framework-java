#!/bin/sh
# GIT_ASKPASS program of build-support/github-publish.sh (Task #1058). git calls it with the prompt as the only argument,
# for example: Username for 'https://github.com': , and after the user name a password prompt that names the user in front of the host.
# It answers only for the host the job is working with (KEKROP_GH_HOST,
# set for that one git command, the host of the repository address) and prints an empty line for any other host, so a
# redirect or a wrong address never receives the token. The token is read from KEKROP_GH_TOKEN in the environment of that
# one git command; it is in no file and no argument.
case "$1" in
  *"//$KEKROP_GH_HOST'"* | *"//x-access-token@$KEKROP_GH_HOST'"*)
    case "$1" in
      Username*) printf '%s\n' "x-access-token" ;;
      *) printf '%s\n' "$KEKROP_GH_TOKEN" ;;
    esac
    ;;
  *) printf '\n' ;;
esac
