import CoreBluetooth

/// The rooms nearby over this device's Bluetooth (see `RoomBeacon`). Its two halves are made only when they're first
/// needed, with "Dispositivi vicini" on: that's when the system asks the user for Bluetooth.
@MainActor
final class BluetoothRadio: NSObject, NearbyRadio {
    var heard: ((String) -> Void)?
    var changed: (() -> Void)?

    private var central: CBCentralManager?
    private var peripheral: CBPeripheralManager?
    private var code: String?
    private var listens = false

    var problem: NearbyProblem? {
        if [.denied, .restricted].contains(CBManager.authorization) { return .notAllowed }
        // (Until the system has answered there's nothing to say.)
        switch central?.state ?? peripheral?.state {
        case .unsupported: return .missing
        case .unauthorized: return .notAllowed
        case .poweredOff: return .off
        default: return nil
        }
    }

    /// An iPhone says it only while the app is in front: the system keeps it to itself otherwise.
    func announce(_ code: String?) {
        guard code != self.code else { return }
        self.code = code
        if code != nil, peripheral == nil {
            peripheral = CBPeripheralManager(delegate: self, queue: .main, options: [CBPeripheralManagerOptionShowPowerAlertKey: false])
        } else {
            advertise()
        }
    }

    func listen(_ on: Bool) {
        guard on != listens else { return }
        listens = on
        if on, central == nil {
            central = CBCentralManager(delegate: self, queue: .main, options: [CBCentralManagerOptionShowPowerAlertKey: false])
        } else {
            scan()
        }
    }

    private func advertise() {
        guard let peripheral, peripheral.state == .poweredOn else { return }
        peripheral.stopAdvertising()
        guard let code else { return }
        peripheral.startAdvertising([CBAdvertisementDataServiceUUIDsKey: [CBUUID(data: RoomBeacon.uuid(code))]])
    }

    private func scan() {
        guard let central, central.state == .poweredOn else { return }
        if listens {
            // Everything around, as the room's code is in the service's name itself; and each time it's heard again:
            // a room no longer heard is one that has gone.
            central.scanForPeripherals(withServices: nil, options: [CBCentralManagerScanOptionAllowDuplicatesKey: true])
        } else {
            central.stopScan()
        }
    }

    nonisolated private static func code(in advertisement: [String: Any]) -> String? {
        if let services = advertisement[CBAdvertisementDataServiceUUIDsKey] as? [CBUUID] {
            for service in services { if let code = RoomBeacon.code(uuid: service.data) { return code } }
        }
        return (advertisement[CBAdvertisementDataManufacturerDataKey] as? Data).flatMap(RoomBeacon.code(manufacturer:))
    }
}

// (Both managers were given the main queue.)
extension BluetoothRadio: CBCentralManagerDelegate, CBPeripheralManagerDelegate {
    nonisolated func centralManagerDidUpdateState(_ central: CBCentralManager) {
        MainActor.assumeIsolated {
            scan()
            changed?()
        }
    }

    nonisolated func centralManager(_ central: CBCentralManager, didDiscover peripheral: CBPeripheral,
                                    advertisementData: [String: Any], rssi RSSI: NSNumber) {
        guard let code = Self.code(in: advertisementData) else { return }
        MainActor.assumeIsolated { heard?(code) }
    }

    nonisolated func peripheralManagerDidUpdateState(_ peripheral: CBPeripheralManager) {
        MainActor.assumeIsolated {
            advertise()
            changed?()
        }
    }
}
