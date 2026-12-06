// SPDX-License-Identifier: MPL-2.0

use super::{Binding, BootTime, Entry, INVALID, Index, Result, Side, Window, routes};
use pact_codec::{Reader, Writer};

impl Binding {
    fn write(&self, w: &mut Writer) -> Result<()> {
        w.array(3)?;
        w.uint(self.generation)?;
        w.bytes(&self.seed)?;
        w.bytes(&self.public)
    }

    fn read(r: &mut Reader<'_>) -> Result<Self> {
        r.array(3)?;
        let generation = r.uint()?;
        if generation == 0 {
            return Err(INVALID);
        }
        Ok(Self {
            generation,
            seed: r.fixed()?,
            public: r.fixed()?,
        })
    }
}

const RECORD_BYTES: usize = 4080;

impl Index {
    pub(crate) fn write(&self, w: &mut Writer) -> Result<()> {
        w.array(4)?;
        self.current.write(w)?;
        match &self.retiring {
            None => w.array(0)?,
            Some((old, window)) => {
                w.array(4)?;
                old.write(w)?;
                w.bytes(&window.start.boot)?;
                w.uint(window.start.millis)?;
                w.uint(window.latest)?;
            }
        }
        w.array(self.routes.0.len().try_into().map_err(|_| INVALID)?)?;
        for entry in &self.routes.0 {
            entry.write(w)?;
        }
        let pad = RECORD_BYTES
            .checked_sub(w.byte_count().checked_add(3).ok_or(INVALID)?)
            .filter(|p| *p >= 256)
            .ok_or(INVALID)?;
        w.bytes(&vec![0; pad])
    }

    pub(crate) fn read(bytes: &[u8]) -> Result<Self> {
        if bytes.len() != RECORD_BYTES {
            return Err(INVALID);
        }
        let mut r = Reader::new(bytes);
        r.array(4)?;
        let mut index = Self::initial(Binding::read(&mut r)?);
        match r.array_in(0..=4)? {
            0 => (),
            4 => {
                let key = Binding::read(&mut r)?;
                let start = BootTime {
                    boot: r.fixed()?,
                    millis: r.uint()?,
                };
                let latest = r.uint()?;
                let window = Window { start, latest };
                if !window.permits(BootTime {
                    millis: latest,
                    ..start
                }) || key.generation.checked_add(1) != Some(index.current.generation)
                    || key.seed == index.current.seed
                    || key.public == index.current.public
                {
                    return Err(INVALID);
                }
                index.retiring = Some((key, window));
            }
            _ => return Err(INVALID),
        }
        let count = r.array_in(0..=routes::LIMIT)?;
        for _ in 0..count {
            let entry = Entry::read(&mut r)?;
            index.routes.reserve(&entry)?;
            if entry.side == Side::Incoming && index.incoming(&entry.route)?.public != entry.public
            {
                return Err(INVALID);
            }
        }
        let pad = r.bytes(RECORD_BYTES)?;
        if pad.len() < 256 || pad.iter().any(|b| *b != 0) {
            return Err(INVALID);
        }
        r.finish()?;
        if u64::try_from(index.routes.0.len()) != Ok(count) {
            return Err(INVALID);
        }
        Ok(index)
    }
}
