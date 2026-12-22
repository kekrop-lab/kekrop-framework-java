### ENGINE-CLASSPATH-1 — One classpath-bytes cache per run serves every classpath reader
- **kind:** req
- **depends:** FRAMEWORK-MATCHING-2

The engine keeps one cache of class-file bytes for the compile classpath. A class is read as a plain resource (`getResourceAsStream` of its internal name plus `.class`) at most once per run, however many readers ask for it, and the type is never classloaded. A class absent from the classpath is not cached as found.

### ENGINE-CLASSPATH-2 — The external-call resolver, the constructor resolver and the hierarchy resolver share that cache
- **kind:** req
- **depends:** ENGINE-CLASSPATH-1, ENGINE-EXTERNAL-18, ENGINE-CONSTRUCTOR-8, ENGINE-HIERARCHY-1

`ClasspathExternalCallResolver`, `ClasspathConstructorResolver` and the class-hierarchy resolver of a run read classpath bytes only through the one cache, so a class that two of them need is read once. Sharing the cache does not change what either existing resolver answers or how it fails.
