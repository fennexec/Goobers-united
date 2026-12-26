package dev.bellum.client.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/** One animation of a Bedrock animation file. */
public final class Movement {
	public record Place(Vector3f position, Vector3f rotation) {
	}

	/** Where the bones are now, against how the model was built. */
	public static final class Pose {
		static final Pose STILL = new Pose();

		private final Map<String, Place> places = new HashMap<>();

		Place of(String bone) {
			return places.get(bone);
		}

		/** Makes a bone movable by hand. */
		public Place at(String bone) {
			return places.computeIfAbsent(bone, key -> new Place(new Vector3f(), new Vector3f()));
		}
	}

	private record Track(float[] times, Vector3f[] values, boolean smooth) {
		static Track of(JsonObject json) {
			TreeMap<Float, Vector3f> keys = new TreeMap<>();
			boolean smooth = false;
			for (Map.Entry<String, JsonElement> entry : json.entrySet()) {
				JsonArray value;
				if (entry.getValue().isJsonObject()) {
					JsonObject key = entry.getValue().getAsJsonObject();
					value = key.getAsJsonArray("post");
					smooth |= key.has("lerp_mode");
				} else {
					value = entry.getValue().getAsJsonArray();
				}
				keys.put(Float.parseFloat(entry.getKey()), new Vector3f(value.get(0).getAsFloat(), value.get(1).getAsFloat(), value.get(2).getAsFloat()));
			}
			float[] times = new float[keys.size()];
			int i = 0;
			for (float time : keys.keySet()) {
				times[i++] = time;
			}
			return new Track(times, keys.values().toArray(new Vector3f[0]), smooth);
		}

		void add(float time, Vector3f to, float x, float y, float z) {
			int next = 0;
			while (next < times.length && times[next] <= time) {
				next++;
			}
			Vector3f value;
			if (next == 0) {
				value = values[0];
			} else if (next == times.length) {
				value = values[next - 1];
			} else {
				float at = (time - times[next - 1]) / (times[next] - times[next - 1]);
				value = smooth ? curve(next, at) : new Vector3f(values[next - 1]).lerp(values[next], at);
			}
			to.add(value.x * x, value.y * y, value.z * z);
		}

		/** Through all points, as fast at each as its neighbours in time suggest, and never beyond a point where it stops. */
		private Vector3f curve(int next, float at) {
			float span = times[next] - times[next - 1];
			Vector3f a = values[next - 1];
			Vector3f b = values[next];
			Vector3f value = new Vector3f();
			for (int i = 0; i < 3; i++) {
				float before = slope(next - 1, i) * span;
				float after = slope(next, i) * span;
				float t2 = at * at;
				float t3 = t2 * at;
				value.setComponent(i, a.get(i) * (2 * t3 - 3 * t2 + 1) + before * (t3 - 2 * t2 + at) + b.get(i) * (3 * t2 - 2 * t3) + after * (t3 - t2));
			}
			return value;
		}

		private float slope(int key, int i) {
			if (key == 0 || key == times.length - 1) {
				return 0;
			}
			float in = (values[key].get(i) - values[key - 1].get(i)) / (times[key] - times[key - 1]);
			float out = (values[key + 1].get(i) - values[key].get(i)) / (times[key + 1] - times[key]);
			return in * out <= 0 ? 0 : 2 * in * out / (in + out);
		}
	}

	private record Bone(Track position, Track rotation) {
	}

	private final float seconds;
	private final Map<String, Bone> bones = new HashMap<>();

	Movement(JsonObject json) {
		seconds = json.get("animation_length").getAsFloat();
		for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject("bones").entrySet()) {
			JsonObject bone = entry.getValue().getAsJsonObject();
			bones.put(entry.getKey(), new Bone(bone.has("position") ? Track.of(bone.getAsJsonObject("position")) : null, bone.has("rotation") ? Track.of(bone.getAsJsonObject("rotation")) : null));
		}
	}

	public float seconds() {
		return seconds;
	}

	/** Adds the movement at a time to a pose. */
	public void apply(Pose pose, float time) {
		bones.forEach((name, bone) -> {
			Place place = pose.at(name);
			if (bone.position != null) { // Bedrock's x points the other way
				bone.position.add(time, place.position, -1, 1, 1);
			}
			if (bone.rotation != null) {
				bone.rotation.add(time, place.rotation, -1, -1, 1);
			}
		});
	}
}
