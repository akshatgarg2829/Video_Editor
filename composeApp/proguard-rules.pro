# R8 rules for the release build.
# Compose, Lifecycle and Coroutines ship their own consumer rules, and the app uses no reflection,
# so nothing extra is needed yet. Add keep rules here when adding libraries that use reflection
# (for example JSON serialization of API models).
