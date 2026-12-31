#pragma once

#include <sched.h>
#include <string>
#include <vector>

namespace assessforge {

struct CpuCore {
    int id;
    long max_khz;   // 0 when the kernel does not tell
    long capacity;  // the kernel's own strength rating, 1024 for the strongest core; 0 when missing
};

struct CpuLayout {
    std::vector<CpuCore> cores;
    std::vector<int> big_cores;  // fastest first
    int recommended_threads;     // 1 or 2
};

/** Reads /sys/devices/system/cpu. `root` is a parameter so that tests can point at a made-up phone. */
CpuLayout read_cpu_layout(const std::string &root = "/sys/devices/system/cpu");

/**
 * Splits cores into strong and weak. Cores stronger than the weakest group count as big; when all cores
 * are equal, or nothing is known, there are no big cores to prefer.
 *
 * The kernel's cpu_capacity decides when every core has one. Clock speed is only the second choice: on
 * the Helio G96 the big cores run at 2.05 GHz and the small ones at 2.00 GHz, although a big core does
 * more than twice the work per clock.
 */
CpuLayout classify_cores(std::vector<CpuCore> cores);

/**
 * Keeps the calling thread on the big cores for as long as the object lives, then restores the old mask.
 * Threads that llama.cpp or ONNX Runtime start in the meantime inherit the mask, which is the point:
 * it pins their workers without touching the app's other threads.
 *
 * Pinning can fail (SELinux, a core that is switched off). That is logged and never fatal.
 */
class BigCoreScope {
public:
    explicit BigCoreScope(const CpuLayout &layout);
    ~BigCoreScope();
    BigCoreScope(const BigCoreScope &) = delete;
    BigCoreScope &operator=(const BigCoreScope &) = delete;

    bool pinned() const { return pinned_; }
    int error() const { return error_; }

private:
    cpu_set_t previous_{};
    bool pinned_ = false;
    int error_ = 0;
};

}  // namespace assessforge
