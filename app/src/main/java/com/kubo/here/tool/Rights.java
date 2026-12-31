package com.kubo.here.tool;

/** The rights that {@code chmod} is asked for: {@code 640}, {@code u+x}, {@code go-rwx}, {@code a=rX}. */
final class Rights {

    private Rights() {
    }

    static int of(String asked, int now, boolean folder) {
        if (asked.matches("[0-7]{1,5}")) {
            return Integer.parseInt(asked, 8);
        }
        int mode = now;
        for (String one : asked.split(",")) {
            int at = 0;
            int who = 0;
            while (at < one.length() && "ugoa".indexOf(one.charAt(at)) >= 0) {
                who |= switch (one.charAt(at++)) {
                    case 'u' -> 04700;
                    case 'g' -> 02070;
                    case 'o' -> 01007;
                    default -> 07777;
                };
            }
            who = who == 0 ? 07777 : who;
            if (at >= one.length()) {
                throw new Regex.Odd("invalid mode: '" + asked + "'");
            }
            while (at < one.length()) {
                char sign = one.charAt(at++);
                if ("+-=".indexOf(sign) < 0) {
                    throw new Regex.Odd("invalid mode: '" + asked + "'");
                }
                int what = 0;
                while (at < one.length() && "+-=".indexOf(one.charAt(at)) < 0) {
                    what |= switch (one.charAt(at++)) {
                        case 'r' -> 0444;
                        case 'w' -> 0222;
                        case 'x' -> 0111;
                        case 'X' -> folder || (mode & 0111) != 0 ? 0111 : 0;
                        case 's' -> 06000;
                        case 't' -> 01000;
                        case 'u' -> (mode >> 6 & 7) * 0111;
                        case 'g' -> (mode >> 3 & 7) * 0111;
                        case 'o' -> (mode & 7) * 0111;
                        default -> throw new Regex.Odd("invalid mode: '" + asked + "'");
                    };
                }
                mode = sign == '+' ? mode | what & who : sign == '-' ? mode & ~(what & who) : mode & ~(who & 0777) | what & who;
            }
        }
        return mode;
    }
}
