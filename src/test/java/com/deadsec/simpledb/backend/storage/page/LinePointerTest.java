package com.deadsec.simpledb.backend.storage.page;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LinePointerTest {

    @Test
    void toIntTest() {
        LinePointer linePointer = new LinePointer((short) 15, (byte) 2, (short) 250);

        int pointer = linePointer.toInt();

        assertThat(pointer).isEqualTo(2031866);
    }

    @Test
    void fromIntTest() {
        LinePointer linePointer = new LinePointer((short) 15, (byte) 2, (short) 250);
        int pointer = 2031866;

        LinePointer generatedLinePointer = LinePointer.fromInt(pointer);

        assertThat(generatedLinePointer).isEqualTo(linePointer);
    }

}