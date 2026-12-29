"""Helpers for two-player scenarios. Import from a scenario script in the scratch copy."""
from drive import *


def use_item(who, name, item):
    """Put an item in the player's hand and right-click with it."""
    srv(f'item replace entity {name} weapon.mainhand with {item}')
    send(who, 'wait 8', 'use', 'wait 8')
    sleep(1.2)


def info(label, who='ab'):
    for w in who:
        send(w, 'info')
    show(label)


def reset(y=-60):
    """Both players face each other two blocks apart on a flat world, healthy."""
    srv('effect clear @a', 'clear @a', f'tp Alice 0.5 {y} 0.5 0 0', f'tp Bob 0.5 {y} 2.5 180 0',
        'effect give @a instant_health 1 10', 'effect give @a saturation 1 10')
    send('a', 'slot 0', 'camera FIRST_PERSON')
    send('b', 'slot 0', 'camera FIRST_PERSON')
    sleep(1.5)


def become(who, name, patron):
    """Learn and choose a patron's abilities, forgetting any others."""
    srv(f'tides forget {name} all', f'tides class {name} {patron}')
    sleep(0.5)


def clean():
    """Remove mobs and restore hearts. Slimes on a flat world will otherwise kill the players."""
    srv('gamerule doMobSpawning false', 'difficulty peaceful', 'kill @e[type=!player]',
        'hearts set Alice 10', 'hearts set Bob 10')
