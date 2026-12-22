package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Three-level chain: a {@link Table @Table} entity whose IMMEDIATE
 * superclass is {@link IndexThreeLevelParentDonor}, itself extending {@link
 * IndexThreeLevelGrandparentDonor}. Its own {@link Index @Index} names the GRANDPARENT donor's {@code
 * code} column, two hops away — the existence check must accept it exactly as it does the one-hop case
 * ({@link IndexOnDonorColumnEntity}).
 */
@Table(indexes = {@Index(columns = "code")})
public class IndexThreeLevelEntity extends IndexThreeLevelParentDonor implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String label;
}
