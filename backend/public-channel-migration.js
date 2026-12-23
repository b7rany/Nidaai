// Consolidate legacy public-room identifiers into the single canonical room "1".
// Only general/public rooms are eligible; private channels are never merged.
module.exports = async function migratePublicChannelToOne(pool) {
  const client = await pool.connect();
  try {
    await client.query("BEGIN");
    const legacyRooms = await client.query(
      `SELECT id, code
         FROM channels
        WHERE code = ANY($1::varchar[])
          AND kind = 'general'
          AND visibility = 'public'
        ORDER BY id
        FOR UPDATE`,
      [["101", "102"]]
    );
    const roomOne = await client.query(
      "SELECT id, kind, visibility FROM channels WHERE code = '1' FOR UPDATE"
    );

    if (roomOne.rowCount &&
        (roomOne.rows[0].kind !== "general" || roomOne.rows[0].visibility !== "public")) {
      throw new Error("Channel code 1 is already assigned to a non-public channel; refusing to overwrite it.");
    }

    let canonicalId = roomOne.rows[0]?.id ?? null;
    const legacy = [...legacyRooms.rows];

    // Rename the oldest legacy room in place if room 1 does not exist.
    if (!canonicalId && legacy.length) {
      const source = legacy.shift();
      await client.query(
        `UPDATE channels
            SET code = '1', name = 'القناة العامة', kind = 'general',
                visibility = 'public', is_active = TRUE, updated_at = NOW()
          WHERE id = $1`,
        [source.id]
      );
      canonicalId = source.id;
    }

    if (!canonicalId) {
      const created = await client.query(
        `INSERT INTO channels (code, name, kind, visibility)
         VALUES ('1', 'القناة العامة', 'general', 'public')
         RETURNING id`
      );
      canonicalId = created.rows[0].id;
    }

    // Move memberships, messages, and invitations before deleting duplicate room rows.
    for (const source of legacy) {
      await client.query(
        `INSERT INTO channel_members (channel_id, user_id, role, joined_at)
         SELECT $1, user_id, role, joined_at
           FROM channel_members
          WHERE channel_id = $2
         ON CONFLICT (channel_id, user_id) DO NOTHING`,
        [canonicalId, source.id]
      );
      await client.query(
        "UPDATE channel_messages SET channel_id = $1 WHERE channel_id = $2",
        [canonicalId, source.id]
      );
      await client.query(
        "UPDATE channel_invitations SET channel_id = $1 WHERE channel_id = $2",
        [canonicalId, source.id]
      );
      await client.query("DELETE FROM channels WHERE id = $1", [source.id]);
    }

    await client.query(
      `UPDATE channels
          SET name = 'القناة العامة', kind = 'general', visibility = 'public',
              is_active = TRUE, updated_at = NOW()
        WHERE id = $1`,
      [canonicalId]
    );
    await client.query("COMMIT");
  } catch (error) {
    await client.query("ROLLBACK");
    throw error;
  } finally {
    client.release();
  }
};
