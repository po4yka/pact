// SPDX-License-Identifier: MPL-2.0

package compatibility

import (
	"bytes"
	"encoding/binary"
	"encoding/hex"
	"math"
	"testing"
	"unicode/utf8"
)

const (
	majorUint   = 0
	majorNegint = 1
	majorBytes  = 2
	majorText   = 3
	majorArray  = 4
	majorMap    = 5
	majorTag    = 6
	majorSimple = 7

	maxDepth         = 16
	maxMapFields     = 64
	maxArrayElements = 64
)

func head(major byte, n uint64) []byte {
	m := major << 5
	switch {
	case n < 24:
		return []byte{m | byte(n)}
	case n <= math.MaxUint8:
		return []byte{m | 24, byte(n)}
	case n <= math.MaxUint16:
		return binary.BigEndian.AppendUint16([]byte{m | 25}, uint16(n))
	case n <= math.MaxUint32:
		return binary.BigEndian.AppendUint32([]byte{m | 26}, uint32(n))
	default:
		return binary.BigEndian.AppendUint64([]byte{m | 27}, n)
	}
}

func cborUint(n uint64) []byte { return head(majorUint, n) }

func bstr(value []byte) []byte { return append(head(majorBytes, uint64(len(value))), value...) }

func tstr(value string) []byte {
	return append(head(majorText, uint64(len(value))), value...)
}

type cursor []byte

func (c *cursor) take(n int) ([]byte, bool) {
	if n < 0 || n > len(*c) {
		return nil, false
	}
	b := (*c)[:n]
	*c = (*c)[n:]
	return b, true
}

func (c *cursor) prefix(expected ...byte) bool {
	b, ok := c.take(len(expected))
	return ok && bytes.Equal(b, expected)
}

func (c *cursor) head() (byte, uint64, bool) {
	h, ok := c.take(1)
	if !ok {
		return 0, 0, false
	}
	major, info := h[0]>>5, h[0]&0x1f
	if info < 24 {
		return major, uint64(info), true
	}
	if info > 27 {
		return 0, 0, false
	}
	width := 1 << (info - 24)
	b, ok := c.take(width)
	if !ok {
		return 0, 0, false
	}
	var n uint64
	for _, x := range b {
		n = n<<8 | uint64(x)
	}
	minimum := [...]uint64{24, math.MaxUint8 + 1, math.MaxUint16 + 1, math.MaxUint32 + 1}[info-24]
	if n < minimum {
		return 0, 0, false
	}
	return major, n, true
}

func (c *cursor) expect(major byte) (uint64, bool) {
	m, n, ok := c.head()
	return n, ok && m == major
}

func (c *cursor) uint() (uint64, bool) { return c.expect(majorUint) }

func (c *cursor) bstr() ([]byte, bool) {
	n, ok := c.expect(majorBytes)
	if !ok || n > uint64(len(*c)) {
		return nil, false
	}
	return c.take(int(n))
}

func (c *cursor) arrayLen() (uint64, bool) { return c.expect(majorArray) }

func (c *cursor) voteCount() (int, bool) {
	n, ok := c.arrayLen()
	if !ok || n < 1 || n > 55 {
		return 0, false
	}
	return int(n), true
}

func (c *cursor) item(depth int) bool {
	if depth > maxDepth {
		return false
	}
	start := *c
	major, n, ok := c.head()
	if !ok {
		return false
	}
	switch major {
	case majorUint, majorNegint:
		return true
	case majorBytes, majorText:
		if n > uint64(len(*c)) {
			return false
		}
		b, _ := c.take(int(n))
		return major == majorBytes || utf8.Valid(b)
	case majorArray:
		if n > maxArrayElements || n > uint64(len(*c)) {
			return false
		}
		for range n {
			if !c.item(depth + 1) {
				return false
			}
		}
		return true
	case majorMap:
		if n > maxMapFields {
			return false
		}
		var previous []byte
		for range n {
			key := *c
			if m, _, ok := c.head(); !ok || (m != majorUint && m != majorNegint) {
				return false
			}
			encoded := key[:len(key)-len(*c)]
			if previous != nil && bytes.Compare(previous, encoded) >= 0 {
				return false
			}
			previous = encoded
			if !c.item(depth + 1) {
				return false
			}
		}
		return true
	case majorSimple:
		return len(start)-len(*c) == 1 && n >= 20 && n <= 22
	}
	return false
}

func canonicalItem(b []byte) bool {
	c := cursor(b)
	return c.item(1) && len(c) == 0
}

func TestHead(t *testing.T) {
	for _, tc := range []struct {
		major byte
		n     uint64
		want  string
	}{
		{majorUint, 0, "00"}, {majorUint, 23, "17"}, {majorUint, 24, "1818"},
		{majorUint, 255, "18ff"}, {majorUint, 256, "190100"}, {majorUint, 65535, "19ffff"},
		{majorUint, 65536, "1a00010000"}, {majorUint, 4294967295, "1affffffff"},
		{majorUint, 4294967296, "1b0000000100000000"}, {majorUint, math.MaxUint64, "1bffffffffffffffff"},
		{majorBytes, 300, "59012c"}, {majorText, 24, "7818"}, {majorArray, 55, "9837"}, {majorMap, 3, "a3"},
	} {
		got := head(tc.major, tc.n)
		if hex.EncodeToString(got) != tc.want {
			t.Errorf("head(%d, %d): got %x, want %s", tc.major, tc.n, got, tc.want)
		}
		c := cursor(got)
		if m, n, ok := c.head(); !ok || m != tc.major || n != tc.n || len(c) != 0 {
			t.Errorf("decode %s: got %d %d %t", tc.want, m, n, ok)
		}
	}
	for _, raw := range []string{
		"", "18", "1817", "190017", "1900ff", "1a0000ffff", "1b00000000ffffffff",
		"1c", "1d", "1e", "1f", "5f", "19ff",
	} {
		b, _ := hex.DecodeString(raw)
		c := cursor(b)
		if _, _, ok := c.head(); ok {
			t.Errorf("head accepted %q", raw)
		}
	}
	long := bytes.Repeat([]byte{0x5a}, 70000)
	if got := bstr(long); hex.EncodeToString(got[:5]) != "5a00011170" || len(got) != 70005 {
		t.Errorf("bstr of 70000 bytes: head %x", got[:5])
	}
	c := cursor(bstr(long))
	if b, ok := c.bstr(); !ok || !bytes.Equal(b, long) || len(c) != 0 {
		t.Error("bstr of 70000 bytes did not decode")
	}
	short := cursor{0x59, 0x01, 0x00, 0x00}
	if _, ok := short.bstr(); ok {
		t.Error("bstr accepted a length past the end of the input")
	}
	if got := capsuleInfoInput(2, bytes.Repeat([]byte{0x33}, 64), 300); !bytes.HasSuffix(got, []byte{0x19, 0x01, 0x2c}) ||
		!bytes.HasPrefix(got, []byte{0x84, 0x6b}) {
		t.Errorf("capsule info input with key version 300: %x", got)
	}
}

func TestCanonicalItem(t *testing.T) {
	nested := func(depth int) []byte {
		return append(bytes.Repeat([]byte{0x81}, depth-1), 0x00)
	}
	wideMap := func(fields int) []byte {
		b := head(majorMap, uint64(fields))
		for i := range fields {
			b = join(b, cborUint(uint64(i)), []byte{0xf6})
		}
		return b
	}
	for name, raw := range map[string][]byte{
		"uint 24":              {0x18, 0x18},
		"negative int":         {0x38, 0x63},
		"long byte string":     bstr(bytes.Repeat([]byte{1}, 300)),
		"text":                 tstr("Pact ✓"),
		"null, false, true":    {0x83, 0xf6, 0xf4, 0xf5},
		"sorted map":           {0xa3, 0x01, 0x00, 0x18, 0x18, 0x00, 0x20, 0x00},
		"depth 16":             nested(16),
		"64 map fields":        wideMap(64),
		"map with 24 as key":   join([]byte{0xa1}, cborUint(24), tstr("x")),
		"array of 25 elements": join(head(majorArray, 25), bytes.Repeat([]byte{0}, 25)),
		"64 array elements":    join(head(majorArray, 64), bytes.Repeat([]byte{0}, 64)),
		"value at depth 16":    append(bytes.Repeat([]byte{0x81}, 14), 0xa1, 0x00, 0x00),
	} {
		if !canonicalItem(raw) {
			t.Errorf("rejected %s: %x", name, raw)
		}
	}
	for name, raw := range map[string][]byte{
		"empty":                  {},
		"two items":              {0x01, 0x02},
		"nonminimal uint":        {0x18, 0x01},
		"nonminimal length":      {0x59, 0x00, 0x01, 0x00},
		"indefinite byte string": {0x5f, 0x41, 0x00, 0xff},
		"indefinite array":       {0x9f, 0x00, 0xff},
		"float":                  {0xf9, 0x3c, 0x00},
		"undefined":              {0xf7},
		"simple value 32":        {0xf8, 0x20},
		"tag":                    {0xc0, 0x00},
		"unsorted map":           {0xa2, 0x02, 0x00, 0x01, 0x00},
		"duplicate map key":      {0xa2, 0x01, 0x00, 0x01, 0x00},
		"length-first map order": {0xa2, 0x20, 0x00, 0x18, 0x18, 0x00},
		"text map key":           {0xa1, 0x61, 0x61, 0x00},
		"invalid UTF-8":          {0x62, 0xff, 0xfe},
		"truncated byte string":  {0x59, 0x01, 0x00, 0x00},
		"array past the input":   {0x9a, 0x7f, 0xff, 0xff, 0xff},
		"depth 17":               nested(17),
		"65 map fields":          wideMap(65),
		"65 array elements":      join(head(majorArray, 65), bytes.Repeat([]byte{0}, 65)),
		"value at depth 17":      append(bytes.Repeat([]byte{0x81}, 15), 0xa1, 0x00, 0x00),
	} {
		if canonicalItem(raw) {
			t.Errorf("accepted %s: %x", name, raw)
		}
	}
}
