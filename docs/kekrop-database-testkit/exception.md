### DATABASE-TESTKIT-EXCEPTION-1 — KekropTestkitException is the module's unchecked failure type for a misconfigured or unusable test rig, never a database error
- **kind:** info

It extends `RuntimeException`, has a message-only and a message-plus-cause constructor, and is thrown by every refusal in this area (blank URL, empty candidate list, builder validation, no provider available, a failed reset or container start). Everything it reports happens before a `KekropDatabase` exists, so reusing `KekropDatabaseException` would make a consumer's `catch` unable to tell "my test rig is not configured" from "the database rejected this statement", which have different remedies. It carries the `Kekrop` prefix because it sits on a consumer-facing surface. It pins `serialVersionUID`.
