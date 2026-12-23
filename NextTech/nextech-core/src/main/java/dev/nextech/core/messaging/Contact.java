package dev.nextech.core.messaging;

import java.util.Objects;
import java.util.UUID;

/**
 * A saved contact: another laptop, identified by its persistent device UUID, with the name this
 * laptop's users gave it. The name is this laptop's own label: it never renames the other laptop,
 * and the other laptop's hostname never changes it.
 *
 * @param device the other laptop's device UUID
 * @param name   the label, cleaned ({@link ContactBook#clean}), 1 to {@link ContactBook#MAX_NAME} characters
 */
public record Contact(UUID device, String name) {
	public Contact {
		Objects.requireNonNull(device, "device");
		name = ContactBook.clean(name);
		if (name.isEmpty()) {
			throw new IllegalArgumentException("a contact needs a name");
		}
	}
}
