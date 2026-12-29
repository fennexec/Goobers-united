#!/usr/bin/env bash
# In the scratch copy: start.sh server|clients|stop
cd "$(dirname "$0")"
case $1 in
server) : > server.in; : > server.log; (tail -n +1 -f server.in | ./gradlew runServer --console=plain > server.log 2>&1 &)
  for i in $(seq 90); do grep -qE 'Done \(|BUILD FAILED' server.log && break; sleep 2; done; grep -E 'Done \(|ERROR|FAILED' server.log | head ;;
clients) mkdir -p run/client run/client2; : > run/client/drive.txt; : > run/client2/drive.txt
  (./gradlew runClient --console=plain -Pconnect=localhost:25599 > alice.log 2>&1 &); sleep 5
  (./gradlew runClient2 --console=plain -Pconnect=localhost:25599 > bob.log 2>&1 &)
  for i in $(seq 90); do [ $(grep -cE '(Alice|Bob) joined the game' server.log) -ge 2 ] && break; sleep 2; done; grep joined server.log; sleep 6 ;;
stop) echo stop >> server.in; sleep 8
  # Only processes started from this directory.
  for p in $(pgrep -f devlaunchinjector); do [[ $(readlink /proc/$p/cwd) == "$PWD"* ]] && kill $p; done
  pkill -f 'tail -n +1 -f server.in'; true ;;
esac
