int main() {
    init(); setup();
    for (;;) {
        loop();
#ifdef __HAS_EVENT
        if (Serial.available()) serialEvent();
#endif
    }
}
