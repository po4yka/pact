// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import CoreBluetooth
    import Foundation

    extension NearbyConnection: @preconcurrency CBPeripheralManagerDelegate {
        /// Reject other centrals without interrupting the selected peer.
        /// A protocol error in this transfer consumes its invitation.
        func rejectRequest(from central: UUID) {
            if recipient == nil || recipient == central { fail() }
        }

        func peripheralManagerDidUpdateState(_ peripheral: CBPeripheralManager) {
            guard peripheral === server else { return }
            switch peripheral.state {
            case .poweredOn:
                guard let serviceID else { fail(); return }
                let service = CBMutableService(type: serviceID, primary: true)
                let characteristic = CBMutableCharacteristic(
                    type: Self.channel,
                    properties: [.read, .write],
                    value: nil,
                    permissions: [.readable, .writeable]
                )
                channel = characteristic
                service.characteristics = [characteristic]
                peripheral.add(service)
            case .unknown: break
            default: fail()
            }
        }

        func peripheralManager(
            _ peripheral: CBPeripheralManager,
            didAdd service: CBService,
            error: (any Error)?
        ) {
            guard peripheral === server else { return }
            guard error == nil else { fail(); return }
            guard let serviceID, service.uuid == serviceID else { fail(); return }
            peripheral.startAdvertising([CBAdvertisementDataServiceUUIDsKey: [serviceID]])
        }

        func peripheralManagerDidStartAdvertising(
            _ peripheral: CBPeripheralManager,
            error: (any Error)?
        ) {
            guard peripheral === server, stream != nil else { return }
            guard error == nil else { fail(); return }
            if recipient == nil { show() }
        }

        func peripheralManager(
            _ peripheral: CBPeripheralManager,
            didReceiveRead request: CBATTRequest
        ) {
            guard peripheral === server else { return }
            guard waitingForRead, request.characteristic.uuid == Self.channel,
                request.central.identifier == recipient, request.offset == 0,
                var stream
            else {
                peripheral.respond(to: request, withResult: .readNotPermitted)
                rejectRequest(from: request.central.identifier)
                return
            }
            do {
                request.value = try stream.next(limit: request.central.maximumUpdateValueLength)
                self.stream = stream
                waitingForRead = false
                peripheral.respond(to: request, withResult: .success)
            } catch {
                peripheral.respond(to: request, withResult: .invalidOffset)
                fail()
            }
        }

        func peripheralManager(
            _ peripheral: CBPeripheralManager,
            didReceiveWrite requests: [CBATTRequest]
        ) {
            guard peripheral === server, let request = requests.first else { return }
            guard requests.count == 1, request.characteristic.uuid == Self.channel,
                request.offset == 0, let value = request.value, !waitingForRead, !validating,
                recipient == nil || recipient == request.central.identifier,
                var stream
            else {
                peripheral.respond(to: request, withResult: .writeNotPermitted)
                rejectRequest(from: request.central.identifier)
                return
            }
            do {
                if value == NearbyStream.finish {
                    let file = try stream.result()
                    peripheral.respond(to: request, withResult: .success)
                    finish(file)
                    return
                }
                if stream.outbound == nil {
                    try stream.append(value)
                } else {
                    guard value == stream.cursor, !stream.complete else {
                        throw NearbyStream.Failure.invalid
                    }
                    waitingForRead = true
                }
                self.stream = stream
                recipient = request.central.identifier
                peripheral.stopAdvertising()
                connected()
                acknowledge(request, on: peripheral)
            } catch {
                peripheral.respond(to: request, withResult: .invalidOffset)
                fail()
            }
        }

        private func acknowledge(_ request: CBATTRequest, on peripheral: CBPeripheralManager) {
            if let validate {
                waitingForRead = false
                validating = true
                self.validate = nil
                Task {
                    let valid = await validate()
                    guard peripheral === server else { return }
                    validating = false
                    waitingForRead = valid
                    peripheral.respond(
                        to: request,
                        withResult: valid ? .success : .unlikelyError
                    )
                    if !valid { fail() }
                }
            } else {
                peripheral.respond(to: request, withResult: .success)
            }
        }
    }
#endif
