# Two-player testing

A real dedicated server and two real clients (Alice and Bob), driven by text commands. Nothing here
is part of the mod: `Driver.java` is copied only into a throwaway copy of the project.

```sh
tools/multiplayer/setup.sh /some/empty/scratch/dir
cd /some/empty/scratch/dir
./start.sh server && ./start.sh clients     # windows open on the desktop
python3 scenario.py                         # your script
./start.sh stop
```

A scenario:

```python
from common import *
mark(); clean(); reset()
become('a', 'Alice', 'fenrir')
send('a', 'key key.tides.active', 'wait 10', 'attack Bob', 'shot bite')
info('after', 'b')          # position, health, windows, Seize, cooldowns
```

Screenshots land in `run/client/screenshots/` and `run/client2/screenshots/`. Driver commands:
`cmd`, `key`, `hold`, `look`, `useon`, `mine`, `block`, `use`, `attack`, `face`, `slot`, `click`,
`menu`, `close`, `camera`, `shot`, `info`, `state`, `wait`, `respawn`, `connect` (see `Driver.java`).

The first client run may stop at a first-launch screen; copy `options.txt` from the project's
`run/client*/` if so.
