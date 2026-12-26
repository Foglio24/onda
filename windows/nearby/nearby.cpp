// seaglass-nearby.exe: the rooms nearby ("Dispositivi vicini") over this PC's Bluetooth, for Seaglass, which starts it
// when it needs it and closes it afterwards. A program of its own so that a fault in a Bluetooth driver can't stop the
// music. Built by .github/workflows/windows.yml; app/src/main/kotlin/com/onda/seaglass/room/NearbyRadio.kt talks to it:
//
//   in   announce ABC234 | quiet | scan | rest       (what to say and whether to listen; it ends with its input)
//   out  radio on|off|missing|denied                 (how Bluetooth is, at first and at each change)
//        heard ABC234                                (a room's code, as in Nearby.kt's RoomBeacon)
//
// On the air there is only the room's code. A PC may not advertise services, so it says it as manufacturer data.

#include <windows.h>

#include <array>
#include <atomic>
#include <cstdio>
#include <iostream>
#include <map>
#include <mutex>
#include <optional>
#include <string>
#include <string_view>

#include <winrt/Windows.Devices.Bluetooth.Advertisement.h>
#include <winrt/Windows.Devices.Bluetooth.h>
#include <winrt/Windows.Devices.Radios.h>
#include <winrt/Windows.Foundation.Collections.h>
#include <winrt/Windows.Foundation.h>
#include <winrt/Windows.Storage.Streams.h>

using namespace winrt;
using namespace winrt::Windows::Devices::Bluetooth;
using namespace winrt::Windows::Devices::Bluetooth::Advertisement;
using namespace winrt::Windows::Devices::Radios;
using namespace winrt::Windows::Storage::Streams;

namespace {

constexpr uint16_t company = 0xFFFF;
constexpr std::string_view mark = "SGR1";
constexpr std::string_view letters = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
constexpr size_t code_length = 6;
/// 5EA61A55-1157-4E70-8A9C- and the code's letters.
constexpr guid service{0x5EA61A55, 0x1157, 0x4E70, {0x8A, 0x9C, 0, 0, 0, 0, 0, 0}};

std::mutex output;

void say(std::string const& line) {
    std::lock_guard lock(output);
    std::cout << line << '\n' << std::flush;
}

bool is_code(std::string_view text) {
    return text.size() == code_length && text.find_first_not_of(letters) == std::string_view::npos;
}

std::optional<std::string> code_of(guid const& uuid) {
    if (uuid.Data1 != service.Data1 || uuid.Data2 != service.Data2 || uuid.Data3 != service.Data3 || uuid.Data4[0] != service.Data4[0] ||
        uuid.Data4[1] != service.Data4[1])
        return std::nullopt;
    std::string code(reinterpret_cast<char const*>(uuid.Data4 + 2), code_length);
    return is_code(code) ? std::optional(code) : std::nullopt;
}

std::optional<std::string> code_of(BluetoothLEManufacturerData const& data) {
    if (data.CompanyId() != company || data.Data().Length() != mark.size() + code_length) return std::nullopt;
    std::array<uint8_t, mark.size() + code_length> bytes{};
    DataReader::FromBuffer(data.Data()).ReadBytes(bytes);
    std::string text(bytes.begin(), bytes.end());
    if (!text.starts_with(mark)) return std::nullopt;
    std::string code = text.substr(mark.size());
    return is_code(code) ? std::optional(code) : std::nullopt;
}

std::optional<std::string> code_of(BluetoothLEAdvertisement const& advertisement) {
    for (auto const& uuid : advertisement.ServiceUuids())
        if (auto code = code_of(uuid)) return code;
    for (auto const& data : advertisement.ManufacturerData())
        if (auto code = code_of(data)) return code;
    return std::nullopt;
}

BluetoothLEManufacturerData beacon(std::string_view code) {
    DataWriter writer;
    std::string text = std::string(mark) + std::string(code);
    writer.WriteBytes(array_view(reinterpret_cast<uint8_t const*>(text.data()), static_cast<uint32_t>(text.size())));
    return BluetoothLEManufacturerData(company, writer.DetachBuffer());
}

/// The PC's Bluetooth, told what to do by the main thread; the system answers on others.
class Nearby {
public:
    ~Nearby() {
        std::lock_guard lock(state);
        code.clear();
        listening = false;
        apply();
        if (radio) radio.StateChanged(radio_token);
    }

    void announce(std::string const& text) {
        std::lock_guard lock(state);
        code = text;
        find();
        apply();
    }

    void listen(bool on) {
        std::lock_guard lock(state);
        listening = on;
        find();
        apply();
    }

    /// Looks for the PC's Bluetooth, if it isn't known yet, and says how it is.
    std::string find() {
        if (!radio) {
            try {
                auto adapter = BluetoothAdapter::GetDefaultAsync().get();
                if (adapter && adapter.IsLowEnergySupported()) radio = adapter.GetRadioAsync().get();
                if (radio)
                    radio_token = radio.StateChanged([this](auto&&...) {
                        std::lock_guard lock(state);
                        tell();
                        apply();
                    });
            } catch (hresult_access_denied const&) {
                return tell("denied");
            } catch (hresult_error const&) {
                radio = nullptr;
            }
        }
        return tell();
    }

private:
    std::string tell(std::string how = "") {
        if (how.empty()) how = !radio ? "missing" : radio.State() == RadioState::On ? "on" : "off";
        if (how != told) say("radio " + how);
        return told = how;
    }

    /// Makes what the system does what was asked for.
    void apply() {
        bool const on = told == "on";
        std::string const wanted = on ? code : "";
        if (wanted != said) {
            stop(publisher);
            said.clear();
            if (!wanted.empty()) {
                try {
                    publisher = BluetoothLEAdvertisementPublisher();
                    publisher.Advertisement().ManufacturerData().Append(beacon(wanted));
                    publisher.Start();
                    said = wanted;
                } catch (hresult_error const&) {
                    publisher = nullptr;
                }
            }
        }
        if (on && listening && !watcher) {
            try {
                watcher = BluetoothLEAdvertisementWatcher();
                watcher.ScanningMode(BluetoothLEScanningMode::Passive);
                watcher.Received([this](auto&&, BluetoothLEAdvertisementReceivedEventArgs const& received) {
                    try {
                        if (auto code = code_of(received.Advertisement())) hear(*code);
                    } catch (hresult_error const&) {
                    }
                });
                watcher.Start();
            } catch (hresult_error const&) {
                watcher = nullptr;
            }
        } else if (!(on && listening)) {
            stop(watcher);
        }
    }

    template <typename T>
    static void stop(T& what) {
        if (!what) return;
        try {
            what.Stop();
        } catch (hresult_error const&) {
        }
        what = nullptr;
    }

    /// Each code once a second, however often it is on the air.
    void hear(std::string const& code) {
        std::lock_guard lock(hearing);
        auto const now = GetTickCount64();
        std::erase_if(heard, [&](auto const& one) { return now - one.second >= 1000; });
        if (heard.size() < 100 && heard.emplace(code, now).second) say("heard " + code);
    }

    std::mutex state;
    Radio radio{nullptr};
    event_token radio_token{};
    std::string told;
    std::string code;
    std::string said;
    bool listening = false;
    BluetoothLEAdvertisementPublisher publisher{nullptr};
    BluetoothLEAdvertisementWatcher watcher{nullptr};

    std::mutex hearing;
    std::map<std::string, ULONGLONG> heard;
};

/// For CI: its own beacon read back, the phones' and what isn't one, and how this PC's Bluetooth is.
int self_test() {
    int failures = 0;
    auto check = [&](bool good, char const* what) {
        say(std::string(good ? "ok   " : "FAIL ") + what);
        if (!good) failures++;
    };
    check(code_of(beacon("ZX9K2M")) == "ZX9K2M", "a PC's beacon is read back");
    check(code_of(beacon("ZX9K2o")) == std::nullopt && code_of(beacon("ZX9K2")) == std::nullopt, "what isn't a code is not a room");
    check(code_of(BluetoothLEManufacturerData(0x004C, beacon("ZX9K2M").Data())) == std::nullopt, "another company's data is not a room");
    check(code_of(guid{0x5EA61A55, 0x1157, 0x4E70, {0x8A, 0x9C, 'A', 'B', 'C', '2', '3', '4'}}) == "ABC234", "a phone's beacon is read");
    check(code_of(guid{0x5EA61A55, 0x1157, 0x4E70, {0x8A, 0x9C, 'a', 'b', 'c', '2', '3', '4'}}) == std::nullopt, "lower case is not a code");
    check(code_of(guid{0x0000180D, 0x0000, 0x1000, {0x80, 0x00, 0x00, 0x80, 0x5F, 0x9B, 0x34, 0xFB}}) == std::nullopt, "another service is not a room");
    BluetoothLEAdvertisement advertisement;
    advertisement.ManufacturerData().Append(BluetoothLEManufacturerData(0x0006, beacon("ZX9K2M").Data()));
    advertisement.ManufacturerData().Append(beacon("ABC234"));
    check(code_of(advertisement) == "ABC234", "a whole advertisement is read");
    Nearby nearby;
    std::string const how = nearby.find();
    check(!how.empty(), "Bluetooth's state is known");
    nearby.announce("ABC234");
    nearby.listen(true);
    nearby.listen(false);
    nearby.announce("");
    check(true, "saying and listening don't stop it");
    return failures == 0 ? 0 : 1;
}

}  // namespace

int main(int argc, char** argv) {
    init_apartment();
    try {
        if (argc > 1 && std::string_view(argv[1]) == "--self-test") return self_test();
        Nearby nearby;
        nearby.find();
        for (std::string line; std::getline(std::cin, line);) {
            if (!line.empty() && line.back() == '\r') line.pop_back();
            if (line.starts_with("announce ") && is_code(line.substr(9))) nearby.announce(line.substr(9));
            else if (line == "quiet") nearby.announce("");
            else if (line == "scan") nearby.listen(true);
            else if (line == "rest") nearby.listen(false);
        }
    } catch (hresult_error const& error) {
        char text[32];
        std::snprintf(text, sizeof text, "error %08X", static_cast<unsigned>(error.code().value));
        say(text);
        return 1;
    }
    return 0;
}
