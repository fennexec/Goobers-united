"""Writes every drawn texture into the mod. Run from tools/art:  python3 -I apply.py"""
import sys; sys.path.insert(0,'.')
import hud, items, totems, progression
from lib import icon
T='../../src/main/resources/assets/tides/textures/'
n=0
for name,im in hud.IMGS.items(): im.save(f'{T}gui/sprites/hud/ability/{name}.png'); n+=1
for name,im in items.IMGS.items(): im.save(f'{T}item/{name}.png'); n+=1
for cls,im in totems.T.items():
    if cls!='arbiter': im.save(f'{T}item/{cls}_totem.png'); n+=1
for name,im in progression.IMGS.items(): im.save(f'{T}item/{name}.png'); n+=1
import arbiter  # the Arbiter set, drawn first
for name,fn in arbiter.OUT.items(): fn().save(f'{T}{name}.png'); n+=1
import hires  # the three upgrade items are drawn at 32x32
for name,fn in hires.OUT.items(): fn().save(f'{T}item/{name}.png'); n+=0
print(n,'textures written')
