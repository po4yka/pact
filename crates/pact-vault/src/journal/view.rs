// SPDX-License-Identifier: MPL-2.0

use super::{Access, Entry, Journal, Phase};

/// Private, local display values. The view carries no authority or transfer bytes.
pub struct ContactView {
    pub label: String,
    pub access: Access,
    pub trust_history: Vec<Access>,
    pub operations: Vec<OperationView>,
}

/// Phase at the last durable transition. A deadline still needs a fresh check.
pub struct OperationView {
    pub incoming: bool,
    pub deadline: u64,
    pub phase: Phase,
    pub bodies_removed: bool,
    pub saved_reply: bool,
}

impl Journal {
    pub(crate) fn view(&self, index: &crate::recipient::Index) -> Vec<ContactView> {
        let operations: Vec<_> = self.operations().collect();
        self.contacts()
            .map(|state| ContactView {
                label: state.contact.label.to_string(),
                access: state.access,
                trust_history: self
                    .events
                    .iter()
                    .filter_map(|event| match event {
                        Entry::Pair(c) if c.relationship == state.contact.relationship => {
                            Some(Access::Active)
                        }
                        Entry::Change(c) if c.relationship == state.contact.relationship => {
                            Some(c.access)
                        }
                        _ => None,
                    })
                    .collect(),
                operations: operations
                    .iter()
                    .filter(|op| op.pending.relationship == state.contact.relationship)
                    .map(|op| OperationView {
                        incoming: op.pending.incoming,
                        deadline: op.pending.deadline,
                        phase: op.phase,
                        bodies_removed: op.pending.request.is_empty(),
                        saved_reply: op.pending.incoming
                            && self
                                .routed_output(op.pending.id, self.closed_through, index)
                                .is_ok(),
                    })
                    .collect(),
            })
            .collect()
    }
}
