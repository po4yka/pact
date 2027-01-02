// SPDX-License-Identifier: MPL-2.0

//! Candidate messages of the admission of a second device and their checks (`protocol/schemas/admission.md`, `docs/ARCHITECTURE.md` §11.1).
//!
//! The new device shows [`Request`]. The admitting device calls [`Admission::start`], shows [`Grant`] and sends [`Admission::package`]. The new device opens it with [`Joining::receive`]. The signed messages of types 13, 14 and 12 come from [`Admission`], which gives the evidence only after it verified both messages of the new device. [`accept_event`] is the check of a contact and of each other device, and [`Joining::join`] is the check of the new device. No function reads or writes storage: the caller makes each change in one transaction.

mod exchange;
mod join;
mod registry;
#[cfg(test)]
pub(crate) mod tests;

pub(crate) use join::check;

pub use exchange::{Admission, Evidence, Selection};
pub use join::{Joining, Newcomer, accept_event};
pub use registry::{Grant, Package, Request, Transcript};
