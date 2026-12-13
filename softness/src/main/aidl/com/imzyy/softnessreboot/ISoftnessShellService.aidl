package com.imzyy.softnessreboot;

interface ISoftnessShellService {
    // Reserved destroy transaction required by Shizuku UserService.
    void destroy() = 16777114;
    String execute(String command) = 1;
}
