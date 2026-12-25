package dev.grimm.tides.contract;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static dev.grimm.tides.contract.Contract.ChangeType.*;
import static org.junit.jupiter.api.Assertions.*;

class ContractBookTest {

	private static final UUID CREATOR = new UUID(0, 1);
	private static final UUID PARTNER = new UUID(0, 2);
	private static final UUID THIRD = new UUID(0, 3);

	private ContractBook book;
	private int id;

	@BeforeEach
	void draft() {
		book = new ContractBook();
		id = book.create(CREATOR, "Trade", 0).id();
		book.invite(id, CREATOR, PARTNER, 0);
		book.edit(id, CREATOR, ADD_TERM, "Deliver iron", 0);
		book.edit(id, CREATOR, CONSEQUENCES, "Pay double", 0);
		book.edit(id, CREATOR, DURATION, "1000", 0);
	}

	private Contract contract() {
		return book.get(id);
	}

	private void activate(long now) {
		book.accept(id, CREATOR, contract().revision(), now);
		book.accept(id, PARTNER, contract().revision(), now);
	}

	@Test
	void becomesActiveOnlyWhenEveryoneAccepts() {
		book.invite(id, CREATOR, THIRD, 0);
		activate(0);
		assertEquals(ContractStatus.PROPOSED, contract().status());
		book.accept(id, THIRD, contract().revision(), 50);
		assertEquals(ContractStatus.ACTIVE, contract().status());
		assertEquals(1050, contract().expiresAt());
	}

	@Test
	void incompleteProposalsCannotBeAccepted() {
		int bare = book.create(CREATOR, "Empty", 0).id();
		assertThrows(ContractException.class, () -> book.accept(bare, CREATOR, 1, 0));
	}

	@Test
	void editingWithdrawsAcceptancesAndOldRevisionsAreRefused() {
		int seen = contract().revision();
		book.accept(id, PARTNER, seen, 0);
		book.edit(id, CREATOR, ADD_TERM, "And gold", 0);
		assertTrue(contract().accepted().isEmpty());
		assertThrows(ContractException.class, () -> book.accept(id, PARTNER, seen, 0));
	}

	@Test
	void onlyTheCreatorWritesAndOnlyParticipantsAnswer() {
		assertThrows(ContractException.class, () -> book.edit(id, PARTNER, ADD_TERM, "x", 0));
		assertThrows(ContractException.class, () -> book.accept(id, THIRD, contract().revision(), 0));
		assertThrows(ContractException.class, () -> book.addWitness(id, CREATOR, PARTNER, 0));
	}

	@Test
	void activeContractsCannotBeChangedAlone() {
		activate(0);
		assertThrows(ContractException.class, () -> book.edit(id, CREATOR, ADD_TERM, "secret", 0));
		assertThrows(ContractException.class, () -> book.withdraw(id, CREATOR));

		book.proposeChange(id, CREATOR, CONSEQUENCES, "Nothing", 1);
		assertEquals("Pay double", contract().consequences());
		assertTrue(contract().awaits(PARTNER));
		assertThrows(ContractException.class, () -> book.proposeChange(id, PARTNER, FULFILLED, "", 1));
		book.reject(id, PARTNER, 2);
		assertEquals("Pay double", contract().consequences());

		book.proposeChange(id, CREATOR, FULFILLED, "", 3);
		book.agree(id, PARTNER, contract().revision(), 4);
		assertEquals(ContractStatus.FULFILLED, contract().status());
		assertThrows(ContractException.class, () -> book.proposeChange(id, CREATOR, BROKEN, "", 5));
	}

	@Test
	void timedContractsExpireOnce() {
		activate(0);
		assertTrue(book.expire(999).isEmpty());
		assertEquals(1, book.expire(1000).size());
		assertEquals(ContractStatus.EXPIRED, contract().status());
		assertTrue(book.expire(2000).isEmpty());
	}

	@Test
	void contractsWithAConditionNeverExpireByThemselves() {
		book.edit(id, CREATOR, CONDITION, "When the bridge is built", 0);
		activate(0);
		assertTrue(book.expire(Long.MAX_VALUE).isEmpty());
	}

	@Test
	void surviveSavingAndKeepNumbering() {
		activate(0);
		book.proposeChange(id, CREATOR, BROKEN, "", 1);
		var saved = ContractBook.CODEC.encodeStart(NbtOps.INSTANCE, book).getOrThrow();
		ContractBook loaded = ContractBook.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();

		Contract copy = loaded.get(id);
		assertEquals(contract().history(), copy.history());
		assertEquals(contract().change(), copy.change());
		assertEquals(contract().parties(), copy.parties());
		loaded.agree(id, PARTNER, copy.revision(), 2);
		assertEquals(ContractStatus.BROKEN, copy.status());
		assertEquals(id + 1, loaded.create(CREATOR, "Next", 0).id());
	}

	@Test
	void unknownVersionsAreNotLoaded() {
		CompoundTag saved = (CompoundTag) ContractBook.CODEC.encodeStart(NbtOps.INSTANCE, book).getOrThrow();
		saved.putInt("version", 99);
		assertTrue(ContractBook.CODEC.parse(NbtOps.INSTANCE, saved).isError());
	}

	@Test
	void durations() {
		assertEquals(30 * 60_000L, Durations.parse("30m"));
		assertEquals(7 * 24 * 3_600_000L, Durations.parse("7d"));
		assertEquals("12h", Durations.format(Durations.parse("12h")));
		for (String bad : new String[] {"", "0d", "5", "d", "-1h", "999999d"}) {
			assertThrows(ContractException.class, () -> Durations.parse(bad), bad);
		}
	}
}
