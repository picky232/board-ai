export default function Tags({ tags }: { tags: string[] }) {
  if (tags.length === 0) return null;
  return (
    <ul className="flex flex-wrap gap-1">
      {tags.map((tag) => (
        <li key={tag} className="rounded-full bg-gray-100 px-2 py-0.5 text-xs text-gray-700">
          #{tag}
        </li>
      ))}
    </ul>
  );
}
