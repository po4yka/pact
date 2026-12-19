// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import CoreBluetooth
    import Foundation
    import Observation

    /// The managers and all their callbacks run on the main queue. A new
    /// transfer gets a new manager. A callback after stop has no stream.
    @Observable
    final class NearbyConnection: NSObject {
        enum State: Equatable {
            case idle, waiting, showing(String), transferring, sent, received, failed
        }

        var serviceID: CBUUID? { stream.map { CBUUID(string: $0.service) } }
        static let channel = CBUUID(string: "A90F7A0D-D650-448B-A830-01A9CDA33C71")

        private(set) var state = State.idle
        @ObservationIgnored var stream: NearbyStream?
        @ObservationIgnored var client: CBCentralManager?
        @ObservationIgnored var server: CBPeripheralManager?
        @ObservationIgnored var peer: CBPeripheral?
        @ObservationIgnored var channel: CBCharacteristic?
        @ObservationIgnored var recipient: UUID?
        @ObservationIgnored var waitingForRead = false
        @ObservationIgnored var validating = false
        @ObservationIgnored private var verifiedFile: Data?
        @ObservationIgnored private var finishing = false
        @ObservationIgnored var validate: (() async -> Bool)?
        @ObservationIgnored private var timer: Task<Void, Never>?
        @ObservationIgnored private var received: ((Data) -> Void)?

        func start(_ stream: NearbyStream, central: Bool, receive: @escaping (Data) -> Void) {
            guard state == .idle else { return }
            self.stream = stream
            received = receive
            state = .waiting
            timer = Task { [weak self] in
                do { try await Task.sleep(for: .seconds(90)) } catch { return }
                self?.fail()
            }
            if central {
                client = CBCentralManager(delegate: self, queue: nil)
            } else {
                server = CBPeripheralManager(delegate: self, queue: nil)
            }
        }

        func fail() {
            guard stream != nil else { return }
            stop()
            state = .failed
        }

        func stop() {
            timer?.cancel()
            timer = nil
            stream = nil
            received = nil
            state = .idle
            peer?.delegate = nil
            client?.delegate = nil
            server?.delegate = nil
            if client?.state == .poweredOn {
                client?.stopScan()
                if let peer { client?.cancelPeripheralConnection(peer) }
            }
            if server?.state == .poweredOn {
                server?.stopAdvertising()
                server?.removeAllServices()
            }
            peer = nil
            channel = nil
            recipient = nil
            waitingForRead = false
            validating = false
            finishing = false
            verifiedFile = nil
            validate = nil
            client = nil
            server = nil
        }

        func finish(_ file: Data?) {
            let receive = received
            stop()
            state = file == nil ? .sent : .received
            if let file { receive?(file) }
        }

        func show(_ code: String) { state = .showing(code) }
        func connected() { state = .transferring }
    }

    extension NearbyConnection: @preconcurrency CBCentralManagerDelegate {
        func centralManagerDidUpdateState(_ central: CBCentralManager) {
            guard central === client else { return }
            switch central.state {
            case .poweredOn:
                guard let serviceID else { fail(); return }
                central.scanForPeripherals(withServices: [serviceID])
            case .unknown: break
            default: fail()
            }
        }

        func centralManager(
            _ central: CBCentralManager,
            didDiscover peripheral: CBPeripheral,
            advertisementData: [String: Any],
            rssi RSSI: NSNumber
        ) {
            guard central === client, peer == nil else { return }
            central.stopScan()
            peer = peripheral
            peripheral.delegate = self
            central.connect(peripheral)
        }

        func centralManager(_ central: CBCentralManager, didConnect peripheral: CBPeripheral) {
            guard central === client, peripheral === peer else { return }
            connected()
            guard let serviceID else { fail(); return }
            peripheral.discoverServices([serviceID])
        }

        func centralManager(
            _ central: CBCentralManager,
            didFailToConnect peripheral: CBPeripheral,
            error: (any Error)?
        ) {
            if peripheral === peer { fail() }
        }

        func centralManager(
            _ central: CBCentralManager,
            didDisconnectPeripheral peripheral: CBPeripheral,
            error: (any Error)?
        ) {
            if peripheral === peer { fail() }
        }
    }

    extension NearbyConnection: @preconcurrency CBPeripheralDelegate {
        func peripheral(_ peripheral: CBPeripheral, didDiscoverServices error: (any Error)?) {
            guard peripheral === peer else { return }
            guard error == nil,
                let service = peripheral.services?.first(where: { $0.uuid == serviceID })
            else { fail(); return }
            peripheral.discoverCharacteristics([Self.channel], for: service)
        }

        func peripheral(
            _ peripheral: CBPeripheral,
            didDiscoverCharacteristicsFor service: CBService,
            error: (any Error)?
        ) {
            guard peripheral === peer else { return }
            guard error == nil, service.uuid == serviceID,
                let channel = service.characteristics?.first(where: { $0.uuid == Self.channel }),
                channel.properties.contains([.read, .write])
            else { fail(); return }
            self.channel = channel
            Task {
                let valid = await validate?() ?? true
                guard peripheral === peer, channel === self.channel else { return }
                guard valid else { fail(); return }
                advance(peripheral, channel)
            }
        }

        private func advance(_ peripheral: CBPeripheral, _ channel: CBCharacteristic) {
            do {
                guard var stream else { throw NearbyStream.Failure.invalid }
                let value: Data
                if stream.complete {
                    verifiedFile = try stream.result()
                    finishing = true
                    value = NearbyStream.finish
                } else if stream.outbound != nil {
                    value = try stream.next(
                        limit: peripheral.maximumWriteValueLength(for: .withoutResponse)
                    )
                    self.stream = stream
                } else {
                    value = stream.cursor
                }
                peripheral.writeValue(value, for: channel, type: .withResponse)
            } catch { fail() }
        }

        func peripheral(
            _ peripheral: CBPeripheral,
            didWriteValueFor characteristic: CBCharacteristic,
            error: (any Error)?
        ) {
            guard peripheral === peer, characteristic === channel, let stream else { return }
            guard error == nil else { fail(); return }
            if finishing {
                finish(verifiedFile)
            } else if stream.outbound == nil {
                peripheral.readValue(for: characteristic)
            } else {
                advance(peripheral, characteristic)
            }
        }

        func peripheral(
            _ peripheral: CBPeripheral,
            didUpdateValueFor characteristic: CBCharacteristic,
            error: (any Error)?
        ) {
            guard peripheral === peer, characteristic === channel, var stream else { return }
            guard error == nil, let frame = characteristic.value else { fail(); return }
            do {
                try stream.append(frame)
                self.stream = stream
                advance(peripheral, characteristic)
            } catch { fail() }
        }
    }
#endif
