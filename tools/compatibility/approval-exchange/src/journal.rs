// SPDX-License-Identifier: MPL-2.0

use crate::api::{ExchangeError::Storage, Result};
use rusqlite::Connection;
use std::{fs::OpenOptions, path::Path};

pub(crate) struct Journal(Connection);

impl Journal {
    pub(crate) fn new(directory: &str) -> Result<Self> {
        let path = Path::new(directory).join("session.sqlite");
        if !path.is_absolute() {
            return Err(Storage);
        }
        OpenOptions::new()
            .write(true)
            .create_new(true)
            .open(&path)
            .map_err(|_| Storage)?;
        let connection = Connection::open(&path).map_err(|_| Storage)?;
        connection
            .execute_batch(
                "PRAGMA synchronous = EXTRA; PRAGMA fullfsync = ON;
            CREATE TABLE messages (id INTEGER PRIMARY KEY, capsule BLOB NOT NULL) STRICT;",
            )
            .map_err(|_| Storage)?;
        Ok(Self(connection))
    }

    pub(crate) fn save(&self, id: u8, capsule: &[u8]) -> Result<()> {
        self.0
            .execute("INSERT INTO messages VALUES (?1,?2)", (id, capsule))
            .map_err(|_| Storage)?;
        Ok(())
    }

    pub(crate) fn read(&self, id: u8, expected: &[u8; 64]) -> Result<Vec<u8>> {
        let bytes: Vec<u8> = self
            .0
            .query_row(
                "SELECT capsule FROM messages WHERE id=?1 AND length(capsule)<=262144",
                [id],
                |row| row.get(0),
            )
            .map_err(|_| Storage)?;
        if &pact_crypto::vault::digest(&bytes) != expected {
            return Err(Storage);
        }
        Ok(bytes)
    }
}
