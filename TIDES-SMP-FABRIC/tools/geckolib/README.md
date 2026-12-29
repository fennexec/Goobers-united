# GeckoLib on Minecraft 1.21.9

GeckoLib has no build for Minecraft 1.21.9. The nearest, `geckolib-fabric-1.21.10` 5.3-alpha-3, only
refuses to load because its `fabric.mod.json` asks for `"minecraft": ">=1.21.10"`. `repack.sh` downloads
that jar, checks its SHA-256, changes that one line to `>=1.21.9` and writes the result to `libs/`, which
`build.gradle` uses as a Maven repository. No class is touched. GeckoLib is MIT licensed.

What was checked against Minecraft 1.21.9 and Fabric API 0.134.1:

- every Minecraft and Fabric class, method and field that its 315 classes name exists (2457 references);
- all 38 entries of its access widener exist;
- its mixins apply and its models draw in the client game test.

If GeckoLib ever publishes a 1.21.9 build, use it instead and delete this folder and `libs/`.
