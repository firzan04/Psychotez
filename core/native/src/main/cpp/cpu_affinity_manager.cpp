#include "cpu_affinity_manager.h"

#include <algorithm>
#include <cerrno>
#include <cstring>
#include <fstream>
#include <unistd.h>

#include "native_log.h"

namespace assessforge {
namespace {

constexpr int kMaxCores = 64;
constexpr int kMaxThreads = 2;  // more workers than fast cores slow each other down on big.LITTLE chips

long read_long(const std::string &path) {
    std::ifstream file(path);
    long value = 0;
    return (file >> value) ? value : 0;
}

bool exists(const std::string &path) { return access(path.c_str(), F_OK) == 0; }

}  // namespace

CpuLayout classify_cores(std::vector<CpuCore> cores) {
    CpuLayout layout;
    layout.cores = std::move(cores);

    const bool rated = !layout.cores.empty() &&
        std::all_of(layout.cores.begin(), layout.cores.end(), [](const CpuCore &core) { return core.capacity > 0; });
    const auto strength = [rated](const CpuCore &core) { return rated ? core.capacity : core.max_khz; };

    long weakest = 0;
    long strongest = 0;
    for (const CpuCore &core : layout.cores) {
        if (strength(core) <= 0) continue;
        weakest = weakest == 0 ? strength(core) : std::min(weakest, strength(core));
        strongest = std::max(strongest, strength(core));
    }
    if (strongest > weakest) {
        std::vector<CpuCore> big;
        for (const CpuCore &core : layout.cores) {
            if (strength(core) > weakest) big.push_back(core);
        }
        std::stable_sort(big.begin(), big.end(), [&](const CpuCore &x, const CpuCore &y) { return strength(x) > strength(y); });
        for (const CpuCore &core : big) layout.big_cores.push_back(core.id);
    }

    const int usable = layout.big_cores.empty() ? static_cast<int>(layout.cores.size())
                                                : static_cast<int>(layout.big_cores.size());
    layout.recommended_threads = std::max(1, std::min(kMaxThreads, usable));
    return layout;
}

CpuLayout read_cpu_layout(const std::string &root) {
    std::vector<CpuCore> cores;
    for (int id = 0; id < kMaxCores; ++id) {
        const std::string dir = root + "/cpu" + std::to_string(id);
        if (!exists(dir)) break;
        cores.push_back({id, read_long(dir + "/cpufreq/cpuinfo_max_freq"), read_long(dir + "/cpu_capacity")});
    }
    if (cores.empty()) {
        const long online = sysconf(_SC_NPROCESSORS_ONLN);
        for (int id = 0; id < std::max(1L, online); ++id) cores.push_back({id, 0, 0});
        AF_LOGW("CPU folder not readable, assuming %ld equal cores", online);
    }
    return classify_cores(std::move(cores));
}

BigCoreScope::BigCoreScope(const CpuLayout &layout) {
    if (layout.big_cores.empty()) return;
    if (sched_getaffinity(0, sizeof(previous_), &previous_) != 0) {
        error_ = errno;
        AF_LOGW("sched_getaffinity failed: errno %d (%s)", error_, std::strerror(error_));
        return;
    }
    cpu_set_t wanted;
    CPU_ZERO(&wanted);
    for (int id : layout.big_cores) CPU_SET(id, &wanted);
    if (sched_setaffinity(0, sizeof(wanted), &wanted) != 0) {
        error_ = errno;
        AF_LOGW("sched_setaffinity refused: errno %d (%s). Going on without pinning.", error_, std::strerror(error_));
        return;
    }
    pinned_ = true;
}

BigCoreScope::~BigCoreScope() {
    if (pinned_ && sched_setaffinity(0, sizeof(previous_), &previous_) != 0) {
        AF_LOGW("could not restore the CPU mask: errno %d", errno);
    }
}

}  // namespace assessforge
