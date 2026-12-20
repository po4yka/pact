// SPDX-License-Identifier: MPL-2.0

use super::{Access, Journal, Phase};

/// Private, local display values. The view carries no authority or transfer bytes.
pub struct ContactView {
    pub label: String,
    pub access: Access,
    pub operations: Vec<OperationView>,
}

/// Phase at the last durable transition. A deadline still needs a fresh check.
pub struct OperationView {
    pub incoming: bool,
    pub deadline: u64,
    pub phase: Phase,
}

impl Journal {
    pub(crate) fn view(&self) -> Vec<ContactView> {
        let operations: Vec<_> = self.operations().collect();
        self.contacts()
            .map(|state| ContactView {
                label: state.contact.label.to_string(),
                access: state.access,
                operations: operations
                    .iter()
                    .filter(|op| op.pending.relationship == state.contact.relationship)
                    .map(|op| OperationView {
                        incoming: op.pending.incoming,
                        deadline: op.pending.deadline,
                        phase: op.phase,
                    })
                    .collect(),
            })
            .collect()
    }
}
